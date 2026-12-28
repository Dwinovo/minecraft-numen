package com.dwinovo.numen.plugins.minecraft.task.dig;

import com.dwinovo.numen.api.permission.GatedAct.Permit;
import com.dwinovo.numen.api.permission.GatedAct.PermitState;
import com.dwinovo.numen.api.task.TaskResult;
import com.dwinovo.numen.script.ErrorKind;
import com.dwinovo.numen.api.area.Cells;
import com.dwinovo.numen.plugins.minecraft.FailureType;
import com.dwinovo.numen.plugins.minecraft.WorkProfile;
import com.dwinovo.numen.plugins.minecraft.act.BlockDigger;
import com.dwinovo.numen.plugins.minecraft.nav.DigQuote;
import com.dwinovo.numen.plugins.minecraft.nav.NavText;
import com.dwinovo.numen.plugins.minecraft.nav.Feet;
import com.dwinovo.numen.plugins.minecraft.task.base.AbstractCompanionTask;
import com.dwinovo.numen.plugins.minecraft.task.move.Arrival;
import com.dwinovo.numen.plugins.minecraft.task.move.Destination;
import com.dwinovo.numen.plugins.minecraft.tools.perception.ScanApi;
import com.dwinovo.numen.api.entity.Harvest;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.sdk.ItemInfo;
import com.dwinovo.numen.plugins.minecraft.pathing.api.Snapshots;
import com.dwinovo.numen.plugins.minecraft.platform.NumenServices;
import com.dwinovo.numen.plugins.minecraft.pathing.search.Goals;
import com.dwinovo.numen.api.permission.Action;
import com.dwinovo.numen.api.permission.Listing;
import com.dwinovo.numen.api.permission.Verdict;
import com.dwinovo.numen.api.task.Preparation;
import com.dwinovo.numen.api.task.TaskState;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.item.ItemEntity;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * {@code minecraft.dig}:挖点名的那些格。一条原子命令,对一个名词(点名的几处)做一种意图(挖):
 * <ul>
 *   <li>挖手够得着的——够不够得着与走过去挖一格的寻路目标是同一个判据({@link Goals#reach}:够得着、身体不占着它),中间隔着什么
 *       不问;手边一格都够不着就先走到够得着剩下最多格的地方({@link #walkTo},到达目标是 {@link Arrival#dig}),挖完够得着的再走,
 *       到挖完或真到不了;走到了仍够不着的,回执说还剩几格、最近一格在哪;</li>
 *   <li>挖出来的东西照原版落在地上,这件活不捡:她的手挖出了哪几件由身体记着({@link Harvest}),这件活开一本账,回执里说这一趟
 *       挖出了什么、其中哪几件此刻还在地上;收工前等它们停稳、过了拾取冷却({@link #settle}),交回的位置才是走过去捡得到的
 *       地方。捡是走过去({@code minecraft.walk}),由她的程序写。</li>
 * </ul>
 * 每一格都经她的手(原版挖掘循环外套权限层),用工具、进实际账。掉不掉东西不拦:手里的工具让它掉不出东西的格照挖,回执说有几格
 * 什么都没掉。点名的目标格本身要主人同意时,动手之前问({@link #permit}):要问就站着等主人点头,不许就带着理由收场。
 *
 * <p>受理 = 此刻真能开始:受理之前({@link #preparation})判有没有手够得着、挖得成、许挖的格,或者有没有能走去挖的;都没有
 * 就当场拒,说清楚为什么,没有任务编号。
 */
public final class DigCompanionTask extends AbstractCompanionTask<DigTaskRecord, DigCompanionTask.Dug> {

    /** 找手够得着的格只翻脚下这一圈:交互距离加眼高再多两格,够得着的格不会在它外面。 */
    private static final int REACH_SPAN = 8;

    private final BlockDigger digger;
    /** 给目标定价、判挖不挖得成的成本模型({@link DigTaskRecord#TARGET_SPEC}),每刻按此刻的身体与权限重组。 */
    private DigQuote pricing;

    /** 挖掉了的点名格,按挖掉的先后。 */
    private final Set<BlockPos> dug = new LinkedHashSet<>();
    /** 挖掉了却什么都没掉的点名格有几格。 */
    private int dropless;
    /** 其中要对口工具才掉东西的那几种方块(回执里说的名字),按挖到的先后。 */
    private final Set<String> droplessForTool = new LinkedHashSet<>();
    /** 物理上挖不成的格:挖不动、贴着流体、顶着落沙。 */
    private final Set<BlockPos> ruledOut = new HashSet<>();
    /** 许可不许挖目标时说的理由(最近一格的);没有为 null。 */
    private String deniedWhy;

    /** 正在走去挖的那些格(够不着的);没在走是 null。 */
    private List<BlockPos> walkingTo;
    /** 刚走到:这一趟走完还是挑不出手边的格,就不再走了(走到了够得着剩下最多格的地方,还是挖不了)。 */
    private boolean justWalked;

    /** 正在挖的目标;没有为 null。 */
    private BlockPos digTarget;
    /** 开始挖 {@link #digTarget} 那一刻它是什么方块、账上记了几件掉落物:碎掉时账没动就是这一格什么都没掉。 */
    private BlockState digState;
    private int dropsBefore;

    /** 这件活里她的手挖出来的掉落物(连同走路途中挖的)记在这本账上:开工时开,收尾时收。 */
    private Harvest.Ledger harvest;

    /** 挖完了,在等挖出来的掉落物停下({@link #settle});等了几刻。 */
    private boolean settling;
    private int settleTicks;
    /** 等掉落物停下最多等几刻:落在地上的十来刻就停,漂在水里的停不下来,到这儿就收。 */
    private static final int MAX_SETTLE_TICKS = 40;

    public DigCompanionTask(NumenPlayer player, DigTaskRecord record) {
        super(player, record);
        this.digger = new BlockDigger(player);
    }

    /**
     * 受理之前:按此刻的身体与权限定价,看手够得着的格里有没有挖得成、许挖的;没有就看够不着的格里有没有能走去挖的
     * (走路的到达目标编得成)。有就受理;都没有就当场拒,说的是开工后收工时同一句话。
     */
    @Override
    protected Preparation preparation() {
        quote();
        if (next() != null) {
            return Preparation.READY;
        }
        List<BlockPos> beyond = beyondReach();
        if (!beyond.isEmpty()) {
            try {
                Destination.of(player, Arrival.dig(beyond), Feet.cell(player));
                return Preparation.READY;
            } catch (IllegalArgumentException cannot) {
                return Preparation.refused(TaskResult.fail(ErrorKind.FAILED, nothingHere(true) + " " + cannot.getMessage(),
                        null, value()));
            }
        }
        return Preparation.refused(TaskResult.fail(nothingHereKind(), nothingHere(true), null, value()));
    }

    /** 手边没有可挖的那一刻是哪一类失败:目标本身不许挖是 denied,挖不成是 failed,其余是够不着。 */
    private ErrorKind nothingHereKind() {
        if (deniedWhy != null) {
            return ErrorKind.DENIED;
        }
        if (!ruledOut.isEmpty() || Feet.of(player) == null) {
            return ErrorKind.FAILED;
        }
        return ErrorKind.OUT_OF_REACH;
    }

    /**
     * 按区块坐标 {@code (cx, cz)} 缓存已加载区块,批量读取时只调 {@code getChunkNow} 绝不触发同步加载。
     * 返回 {@code null} 显式表示区块未加载,而不是空气或虚空空气。
     */
    static final class ChunkCache<C> {
        @FunctionalInterface
        public interface ChunkLookup<C> {
            C getChunkNow(int cx, int cz);
        }

        @FunctionalInterface
        public interface StateReader<C> {
            BlockState read(C chunk, BlockPos pos);
        }

        private final ChunkLookup<C> lookup;
        private final StateReader<C> reader;
        private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        private final Long2ObjectOpenHashMap<C> cache = new Long2ObjectOpenHashMap<>();
        private boolean hasLast;
        private long lastKey;
        private C lastChunk;

        public ChunkCache(ChunkLookup<C> lookup, StateReader<C> reader) {
            this.lookup = lookup;
            this.reader = reader;
        }

        public static ChunkCache<LevelChunk> of(Level level) {
            return new ChunkCache<>(level.getChunkSource()::getChunkNow, LevelChunk::getBlockState);
        }

        public C chunkNow(int cx, int cz) {
            long key = ChunkPos.asLong(cx, cz);
            if (hasLast && key == lastKey) {
                return lastChunk;
            }
            C chunk;
            if (cache.containsKey(key)) {
                chunk = cache.get(key);
            } else {
                chunk = lookup.getChunkNow(cx, cz);
                cache.put(key, chunk);
            }
            hasLast = true;
            lastKey = key;
            lastChunk = chunk;
            return chunk;
        }

        /** 若 {@code (x, z)} 所在区块已加载则返回方块状态;未加载返回 {@code null}。 */
        public BlockState stateIfLoaded(int x, int y, int z) {
            C chunk = chunkNow(SectionPos.blockToSectionCoord(x), SectionPos.blockToSectionCoord(z));
            if (chunk == null) {
                return null;
            }
            cursor.set(x, y, z);
            return reader.read(chunk, cursor);
        }
    }

    /** 只读一遍身体与区块，同一个小节连最近的 64 格都进不去时不再查方块。 */
    private List<BlockPos> beyondReach() {
        Feet here = Feet.of(player);
        var stats = here == null ? null : Snapshots.stats(player);
        ChunkCache<LevelChunk> chunks = ChunkCache.of(player.level());
        return r.cells.nearest(player.blockPosition(), MAX_WALK_TARGETS, (x, y, z, seen) -> {
            BlockPos cell = new BlockPos(x, y, z);
            if (ruledOut.contains(cell) || (here != null && here.in(Goals.reach(cell, stats)))) return false;
            BlockState state = chunks.stateIfLoaded(x, y, z);
            // 没加载时还不能断言是空气。留作走近后再查的目标，已挖过的格不重复派给寻路。
            return state == null ? !dug.contains(cell) : DigTaskRecord.wants(seen, state);
        });
    }

    /** 一次走去挖最多点名几格(由近及远):寻路的目标也只取最近的这么多。 */
    private static final int MAX_WALK_TARGETS = 64;

    /** 够不着的格里挖了不用问主人的、挖得成的:手边这一格要问主人时,先走去挖它们。 */
    private List<BlockPos> unaskedBeyond() {
        List<BlockPos> out = new ArrayList<>();
        ChunkCache<LevelChunk> chunks = ChunkCache.of(player.level());
        for (BlockPos cell : beyondReach()) {
            BlockState state = chunks.stateIfLoaded(cell.getX(), cell.getY(), cell.getZ());
            if (state == null) continue;
            if (pricing.breakable(cell, state) && !pricing.asks(cell, state)
                    && Double.isFinite(pricing.price(cell, state).cost())) {
                out.add(cell);
            }
        }
        return out;
    }

    @Override
    protected void onStart() {
        com.dwinovo.numen.plugins.minecraft.Constants.LOG.info("[numen-task] dig start targets={} count={} what={} feet={}",
                r.label, r.count, r.what, player.blockPosition().toShortString());
        harvest = player.harvest().open();
    }

    @Override
    protected TaskState onTick() {
        r.setDug(dug.size());
        if (settling) {
            return settle();
        }
        if (r.count != DigTaskRecord.ALL && dug.size() >= r.count) {
            return settle();
        }
        quote();
        if (walkingTo != null) {
            return walking();
        }
        Level level = player.level();
        // 接着挖正在挖的那一格,锁住它直到碎掉或她站的地方够不着了
        if (digTarget != null) {
            // 这一格送过一次 STOP、方块还在时,它随时可能没了:那一刻它不再"要挖",但那是挖掉了,由鼠标报,不能当"不用挖了"丢掉
            if (digger.stopSent()
                    || (r.wantsAt(digTarget, level.getBlockState(digTarget)) && reaches(Feet.of(player), digTarget))) {
                return digProgress(digTarget);
            }
            digger.cancel();
            digTarget = null;
        }
        if (!bodySettled()) {
            // 脚下那一格刚挖掉、正往下落:落定了再从新的站处看(浮在水面上不是在落)
            return TaskState.RUNNING;
        }
        BlockPos target = next();
        if (target != null && !justWalked) {
            // 手边这一格要问主人(同一套定价里贵十倍)而别处有不用问的:先走去挖不用问的,不剔除要问的
            List<BlockPos> unasked = pricing.asks(target, level.getBlockState(target)) ? unaskedBeyond() : List.of();
            if (!unasked.isEmpty()) {
                walkingTo = unasked;
                return walking();
            }
        }
        if (target == null) {
            List<BlockPos> beyond = justWalked ? List.of() : beyondReach();
            if (!beyond.isEmpty()) {
                walkingTo = beyond;
                return walking();
            }
            if (dug.isEmpty()) {
                fail(nothingHere(false) + harvestLine(), FailureType.OUT_OF_REACH);
                return TaskState.FAILED;
            }
            return settle();
        }
        justWalked = false;
        // 动手之前:这一格交给权限层。要问就站着等主人,不许就带着理由收场
        Permit permit = gate().permit(Action.breakBlock(target, level.getBlockState(target)));
        if (permit.state() == PermitState.WAITING) {
            player.controls().stop();
            return TaskState.RUNNING;
        }
        if (permit.state() == PermitState.REFUSED) {
            fail("did not dig " + Listing.coords(target) + ": " + permit.refusal() + "; " + tally() + "." + harvestLine(),
                    FailureType.REFUSED);
            return TaskState.FAILED;
        }
        return digProgress(target);
    }

    // ---- 收工 ----

    /**
     * 挖完了:等这一趟挖出来、还在地上的掉落物停下再收工。刚挖出来的东西还在弹、在滑,也还在拾取冷却里;交回的 {@code on_ground}
     * 说的是它们停在哪,走到那儿就捡得起来,所以等它们停稳、冷却过了才交。最多等 {@link #MAX_SETTLE_TICKS} 刻。
     */
    private TaskState settle() {
        settling = true;
        if (settleTicks++ < MAX_SETTLE_TICKS && dropsUnsettled()) {
            return TaskState.RUNNING;
        }
        return TaskState.SUCCESS;
    }

    /** 这一趟挖出来的掉落物里还有没停下的:没落地、还在滑(原版判它还要不要挪动的同一个界),或拾取冷却没过。 */
    private boolean dropsUnsettled() {
        for (Harvest.Drop drop : harvest.drops()) {
            ItemEntity item = drop.entity();
            if (item.isRemoved()) {
                continue;
            }
            if (!item.onGround() || item.getDeltaMovement().horizontalDistanceSqr() > 1.0E-5
                    || NumenServices.VANILLA.pickupDelay(item) > 0) {
                return true;
            }
        }
        return false;
    }

    // ---- 走去挖 ----

    /**
     * 走到够得着剩下最多格的地方({@link Arrival#dig} 挑):走完了回来再挖手边够得着的。走不到(没路、被拒、超时)就带着那一趟的
     * 原因收场,挖到的照实交代。
     */
    private TaskState walking() {
        TaskResult walked = walkTo(Arrival.dig(walkingTo));
        if (walked == null) {
            return TaskState.RUNNING;
        }
        walkingTo = null;
        if (!walked.success()) {
            fail(walked.message() + "; " + tally() + "." + harvestLine(), lastFailure());
            return TaskState.FAILED;
        }
        justWalked = true;
        return TaskState.RUNNING;
    }

    // ---- 挑哪一格 ----

    /** 按此刻的身体与权限重组给目标定价的成本模型。 */
    private void quote() {
        pricing = DigQuote.of(player, DigTaskRecord.TARGET_SPEC);
    }

    /** 站在 {@code here} 手够不够得着 {@code cell}(够得着、身体不占着它):与走过去挖它的到达目标是同一个({@link Goals#reach})。 */
    private boolean reaches(Feet here, BlockPos cell) {
        return here != null && here.in(Goals.reach(cell, Snapshots.stats(player)));
    }

    /**
     * 下一格挖哪一格:此刻还要挖、手够得着、挖得成、许挖的格里价钱最低的,一样贵挑近的;一格都没有为 null。挖不成的顺手记账,
     * 回执交代。
     */
    private BlockPos next() {
        Feet here = Feet.of(player);
        if (here == null) {
            return null;
        }
        Level level = player.level();
        BlockPos eye = BlockPos.containing(player.getEyePosition());
        BlockPos best = null;
        double bestCost = Double.POSITIVE_INFINITY;
        for (BlockPos cell : wantedInReach(here)) {
            BlockState state = level.getBlockState(cell);
            if (!pricing.breakable(cell, state)) {
                ruledOut.add(cell);
                continue;
            }
            DigQuote.Price price = pricing.price(cell, state);
            if (!Double.isFinite(price.cost())) {
                deniedWhy = price.refusal() instanceof Verdict verdict ? verdict.reason()
                        : "the permission layer does not allow it";
                continue;
            }
            if (price.cost() < bestCost || (price.cost() == bestCost && cell.distSqr(eye) < best.distSqr(eye))) {
                best = cell;
                bestCost = price.cost();
            }
        }
        return best;
    }

    /** 点名的格里此刻还要挖、站在 {@code here} 手够得着的那些,由近及远。只翻脚下 {@link #REACH_SPAN} 这一圈。 */
    private List<BlockPos> wantedInReach(Feet here) {
        if (here == null) {
            return List.of();
        }
        Level level = player.level();
        List<BlockPos> out = new ArrayList<>();
        Cells.sphere(here.node(), REACH_SPAN).forEach((x, y, z, unused) -> {
            BlockPos p = new BlockPos(x, y, z);
            if (r.cells.contains(p) && DigTaskRecord.wants(r.cells.seenAt(p), level.getBlockState(p))
                    && reaches(here, p)) {
                out.add(p);
            }
        });
        out.sort(Comparator.comparingDouble(here.node()::distSqr));
        return out;
    }

    /** 点名的格里此刻还要挖的那些({@link DigTaskRecord#wants}),由近及远:整块翻一遍,只在回执里用。 */
    private List<BlockPos> wanted() {
        Level level = player.level();
        BlockPos feet = player.blockPosition();
        List<BlockPos> out = new ArrayList<>();
        r.cells.forEach((x, y, z, seen) -> {
            BlockPos p = new BlockPos(x, y, z);
            if (DigTaskRecord.wants(seen, level.getBlockState(p))) {
                out.add(p);
            }
        });
        out.sort(Comparator.comparingDouble(feet::distSqr));
        return out;
    }

    // ---- 挖 ----

    /** 挖一刻(挖掘器自己把挖它最快的那件拿到手上);碎掉的那一刻记进挖掉的账,这一格什么都没掉也记下。 */
    private TaskState digProgress(BlockPos pos) {
        if (!pos.equals(digTarget)) {
            digTarget = pos.immutable();
            digState = player.level().getBlockState(pos);
            dropsBefore = dropCount();
        }
        switch (digger.digStep(pos, this::recordAction)) {
            case BROKE -> {
                if (dropCount() == dropsBefore) {
                    dropless++;
                    if (digState.requiresCorrectToolForDrops() && !WorkProfile.of(player).instaBreak()) {
                        droplessForTool.add(NavText.name(digState));
                    }
                }
                digTarget = null;
                dug.add(pos.immutable());
            }
            case REFUSED -> {
                // 动手前放行之后世界变了:权限层或服务端的拒绝就是这件活的结果
                fail("did not dig " + Listing.coords(pos) + ": " + digger.refusal().reason() + "; " + tally() + "."
                        + harvestLine(), FailureType.REFUSED);
                return TaskState.FAILED;
            }
            // 身体被挪开了、这一下没按:放下它,下一刻按此刻站的地方重挑
            case OUT_OF_REACH -> digTarget = null;
            case PROGRESSING -> {
            }
        }
        return TaskState.RUNNING;
    }

    // ---- 回执 ----

    /** 够不着的那一截(以 {@code "; "} 起头):还剩几格够不着、最近一格在哪;都够得着是空串。 */
    private String outOfReach() {
        Feet here = Feet.of(player);
        List<BlockPos> beyond = new ArrayList<>();
        for (BlockPos cell : wanted()) {
            if (!reaches(here, cell)) {
                beyond.add(cell);
            }
        }
        if (beyond.isEmpty()) {
            return "";
        }
        BlockPos near = beyond.get(0);
        long blocks = Math.round(Math.sqrt(player.blockPosition().distSqr(near)));
        return "; " + beyond.size() + " more cell(s) of " + r.what + " are out of my reach from here, the nearest at "
                + Listing.coords(near) + " about " + blocks + " blocks away";
    }

    /**
     * 手边没有可挖的了(受理时就没有,或开工后一格没挖成)时说的那句话:按缘由——目标本身不许挖、挖不成,或者够得着的
     * 一格都没有;接着是够不着的在哪、下一步怎么写。
     *
     * @param before 受理之前说(还没开工)
     */
    private String nothingHere(boolean before) {
        String head = before ? "I did not start: " : "I dug nothing: ";
        Feet here = Feet.of(player);
        String why;
        if (deniedWhy != null) {
            why = "breaking the " + wantedInReach(here).size() + " cell(s) of " + r.what + " within my reach is refused: "
                    + deniedWhy;
        } else if (!ruledOut.isEmpty()) {
            BlockPos first = ruledOut.iterator().next();
            String refused = pricing.whyNot(first);
            why = refused != null
                    ? com.dwinovo.numen.plugins.minecraft.task.move.GotoReminders.cantDig(first, NavText.name(player.level().getBlockState(first)),
                            refused) + (ruledOut.size() > 1 ? " (and " + (ruledOut.size() - 1) + " more)" : "")
                    : ruledOut.size() + " cell(s) of " + r.what + " within my reach can't be broken here (unbreakable, or "
                            + "fluid or loose falling blocks beside them)";
        } else if (here == null) {
            why = "I am not standing anywhere (falling or stuck in a block), so nothing is within reach";
        } else {
            why = "none of the cells of " + r.what + " still to dig is within my reach where I stand";
        }
        return head + why + outOfReach() + leftovers() + ".";
    }

    /** 要挖却没挖成的各因为什么(以 {@code "; "} 起头);都没有是空串。 */
    private String leftovers() {
        return ruledOut.isEmpty() ? "" : "; not dug: " + ruledOut.size() + " can't be broken here";
    }

    /** {@code dug 3 cells of iron_ore}。 */
    private String tally() {
        return "dug " + dug.size() + " cell(s) of " + r.label;
    }

    /**
     * 这一趟挖出了什么那一句(以空格起头):挖出来的各几个,其中此刻还在地上的各几个、怎么捡;挖掉了却什么都没掉的有几格,
     * 其中要对口工具才掉东西的是哪几种、去哪儿看手上这件行不行;一格没挖、什么都没记是空串。和交回的值({@link #value})读的是
     * 同一本账。
     */
    private String harvestLine() {
        if (harvest == null) {
            return "";
        }
        List<DugOut> dropped = dropped();
        if (dropped.isEmpty()) {
            return dug.isEmpty() ? "" : " Nothing dropped." + toolLine();
        }
        StringBuilder out = new StringBuilder(" Dug out: ").append(counts(dropped));
        List<DugOut> lying = lying();
        if (lying.isEmpty()) {
            out.append(", none of it on the ground now.");
        } else {
            out.append(". Of that, on the ground now: ").append(counts(lying))
                    .append(" (each an Item in the result's on_ground; minecraft.walk(item) walks to one and picks it up).");
        }
        if (dropless > 0) {
            out.append(' ').append(dropless).append(" of the cells I dug dropped nothing.").append(toolLine());
        }
        return out.toString();
    }

    /** {@code 3 raw_iron, 2 cobblestone}。 */
    private static String counts(List<DugOut> items) {
        List<String> parts = new ArrayList<>(items.size());
        for (DugOut d : items) {
            String id = d.item();
            parts.add(d.count() + " " + id.substring(id.indexOf(':') + 1));
        }
        return String.join(", ", parts);
    }

    /** 什么都没掉的格里有要对口工具才掉东西的:是哪几种、去哪儿看手上这件行不行(以空格起头);没有是空串。 */
    private String toolLine() {
        if (droplessForTool.isEmpty()) {
            return "";
        }
        return " " + String.join(", ", droplessForTool) + " drops only when dug with a tool that fits it; "
                + "minecraft.block(pos) says whether the one in hand does.";
    }

    /** 账上此刻记了几件掉落物。 */
    private int dropCount() {
        return harvest == null ? 0 : harvest.drops().size();
    }

    /** 这一趟挖出来的,同一样东西合成一笔,按第一次挖到的先后;件数是掉出来那一刻的。 */
    private List<DugOut> dropped() {
        Map<String, Integer> byItem = new LinkedHashMap<>();
        for (Harvest.Drop drop : harvest.drops()) {
            byItem.merge(BuiltInRegistries.ITEM.getKey(drop.item()).toString(), drop.count(), Integer::sum);
        }
        return tallied(byItem);
    }

    /** 其中此刻还在地上的,同一样东西合成一笔:回执里用,件数是地上那几只此刻的。 */
    private List<DugOut> lying() {
        Map<String, Integer> byItem = new LinkedHashMap<>();
        for (ItemInfo item : onGround()) {
            byItem.merge(item.item(), item.count(), Integer::sum);
        }
        return tallied(byItem);
    }

    private static List<DugOut> tallied(Map<String, Integer> byItem) {
        List<DugOut> out = new ArrayList<>(byItem.size());
        byItem.forEach((item, count) -> out.add(new DugOut(item, count)));
        return out;
    }

    /**
     * 这一趟挖出来的掉落物里此刻还在地上的那几只,由近及远,每只是 {@code minecraft.entities} 列它时的那一行。被捡走的、
     * 并进别的一堆的、烧掉的不在里面。
     */
    private List<ItemInfo> onGround() {
        List<ItemInfo> out = new ArrayList<>();
        for (Harvest.Drop drop : harvest.drops()) {
            if (!drop.entity().isRemoved()) {
                out.add(ScanApi.item(player, drop.entity()));
            }
        }
        out.sort(Comparator.comparingDouble(item -> item.entity().distance().orElse(0.0)));
        return out;
    }

    /** 这本账在回执拼之前收口:回执和交回的值都读这一份。 */
    @Override
    protected void closeBooks() {
        if (harvest != null) {
            harvest.close();
        }
    }

    @Override
    protected void cleanup() {
        super.cleanup();
        digger.cancel();
    }

    /** 挖出来的一样东西。 */
    @com.dwinovo.numen.api.sdk.Doc("Something the dig dug out.")
    public record DugOut(@com.dwinovo.numen.api.sdk.Doc("The item id, minecraft:raw_iron.") String item,
                          @com.dwinovo.numen.api.sdk.Doc("How many dropped.") int count) {}

    /** {@code minecraft.dig} 交回的值。 */
    @com.dwinovo.numen.api.sdk.Doc("What a dig did.")
    public record Dug(@com.dwinovo.numen.api.sdk.Doc("Cells it dug.") int dug,
                      @com.dwinovo.numen.api.sdk.Doc("Cells of what you gave still to dig.") int left,
                      @com.dwinovo.numen.api.sdk.Doc("Of those, how many your hand does not reach from where you stand.")
                      int outOfReach,
                      @com.dwinovo.numen.api.sdk.Doc("The nearest of those out of reach.") java.util.Optional<BlockPos> nearest,
                      @com.dwinovo.numen.api.sdk.Doc("What it dug out, the walk's digging included: one entry per item, "
                              + "counted as it dropped.") List<DugOut> drops,
                      @com.dwinovo.numen.api.sdk.Doc("Those drops still lying on the ground when it ended, nearest first, "
                              + "each the Item minecraft.entities lists: minecraft.walk(item) walks to one and "
                              + "picks it up.") List<ItemInfo> onGround,
                      @com.dwinovo.numen.api.sdk.Doc("Cells it dug that dropped nothing.") int withoutDrops) {}

    /**
     * 挖了几格、点名的里还剩几格要挖、其中几格站在这儿够不着、够不着里最近的那一格、这一趟挖出了什么与其中还在地上的那几只、
     * 挖掉了却什么都没掉的有几格(和回执那一句同一本账)。
     */
    @Override
    protected Dug value() {
        Feet here = Feet.of(player);
        List<BlockPos> left = wanted();
        BlockPos near = null;
        int beyond = 0;
        for (BlockPos cell : left) {
            if (!reaches(here, cell)) {
                beyond++;
                if (near == null) {
                    near = cell;
                }
            }
        }
        return new Dug(dug.size(), left.size(), beyond, java.util.Optional.ofNullable(near),
                harvest == null ? List.of() : dropped(), harvest == null ? List.of() : onGround(), dropless);
    }

    /** 收工:挖了几格;手边还能挖却因为 {@code count} 停下的说一句;够不着的在哪、怎么去;这一趟挖出了什么。 */
    @Override
    protected String successMessage() {
        String stopped = r.count != DigTaskRecord.ALL && dug.size() >= r.count ? " (the count " + r.count
                + " I was given)" : "";
        return tally() + stopped + outOfReach() + leftovers() + "." + harvestLine();
    }

    @Override
    protected String timeoutMessage() {
        return "timed out after I " + tally() + outOfReach() + "." + harvestLine();
    }

    @Override
    protected String cancelledMessage() {
        return "interrupted after I " + tally() + "." + harvestLine();
    }
}
