package com.dwinovo.numen.plugins.minecraft.scan;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * 读"这一圈里有什么"的出口,全仓就这一个:找目标方块({@link #start}——{@code minecraft.scan.blocks} 问"附近有哪些"、
 * {@code nearest_block} 问"最近的那个在哪",只差 {@code want} 和半径)与清点方块种类({@link #census}——{@code block_types}
 * 问"附近有哪些种类",读法在 {@link BlockCensus})。
 *
 * <p>走法是 {@link SectionWalk}:从中心所在 chunk 起按 {@link RingSpiral} 逐环外扩走 chunk 列,每列内 section 的顺序和何时
 * 可以收工都问 {@link SearchGeometry}:攒够的 {@code want} 个一旦比下一环最近的可能还近,立刻停——这是精确界,停下来的
 * 结果和走满全程逐字一致。跨 tick 续。这里负责名单与逐刻推进,和找目标方块那一种读法({@link TargetReader})。
 *
 * <h2>读地形经共享索引</h2>
 * 每一节的内容由 {@link TargetIndex} 答:它按 section 记着每种登记方块的位置,由方块变更钩子保持新鲜。
 * 搜索在跑的那几刻登记自己的目标;要反复找同几种方块的任务用 {@link #hold} 持有登记,期间的每次搜索读的
 * 都是热缓存,不必重读地形。
 *
 * <h2>收工按工作量,节奏按每刻的预算</h2>
 * 一次搜索最多看 {@link SectionWalk#MAX_SECTIONS} 节,看满就停,手上的就是离中心最近的那一片。结论——命中了哪些、覆盖到哪、
 * 有没有截断——只取决于问法和世界,与机器快慢、索引冷热无关:同一个问题在快机器和慢机器上给出同一个答案,慢机器只是晚几刻给。
 *
 * <p>每刻推进多少归 {@link SearchBudget}:真读一节(构建条目,或现场读一节铺天盖地的目标)花一个
 * {@link SearchBudget#trySectionRead} 配额;索引已有新鲜条目、palette 就能排除、整节在球外的,不花配额,
 * 只受同一份墙钟约束({@link SearchBudget#withinTime})。墙钟只决定这一刻停在哪、下一刻从哪接着来,
 * 不决定走多远。
 *
 * <h2>已加载地形就是边界</h2>
 * 没加载的列跳过并计数,绝不去加载它:读它会把服务端线程按在区块 IO 或地形生成上,而一次查询没有理由
 * 为了回答自己而把世界变大。跳过的列数随 {@link Coverage} 回去,让回执说得清覆盖到哪——那边的方块是
 * "不知道",不是"没有"。
 *
 * <h2>为什么在主线程</h2>
 * {@code LevelChunkSection} 的调色板是可变的,主线程随时可能就地扩容,后台读到一半会炸。所以读地形只能
 * 排队,靠配额与墙钟顶住 tick。
 *
 * <p>它<b>不占身体、不进任务队列</b>:她该走走该挖挖,搜索在后头自己推进。服务端主线程,由两个 loader 的
 * tick 末钩子驱动。
 */
public final class BlockSearch {

    static {
        // 搜索与索引描述的都是一个具体的世界,世界没了就得跟着没;清理跟状态同居。见 ServerLifecycle。
        com.dwinovo.numen.api.platform.ServerLifecycle.onStopped(BlockSearch::dropAll);
    }

    /**
     * Collect cap — bounds memory and sort; ring order means what is kept is the nearest area.
     * Passing it as {@code want} asks for every hit in the radius: the cap ends the walk before
     * the stop rule could.
     */
    public static final int MAX_COLLECT = 8_192;
    /** 索引驱逐清扫周期(tick)。 */
    private static final int EVICT_SWEEP_TICKS = 200;

    private static final List<BlockSearch> JOBS = new ArrayList<>();
    private static int nextId = 1;
    private static int sweepTimer;

    private final int id = nextId++;
    /** What was asked for, short enough for one log line: {@code iron_ore} / {@code iron_ore+1}. */
    private final String label;
    private final UUID entityUuid;
    private final SectionWalk walk;
    private final SectionWalk.Reader reader;
    /** 走完之后交结果:一次走法的覆盖账与读法攒下的东西。 */
    private final Consumer<Coverage> onDone;

    /**
     * One scan's answer plus its coverage ledger. The caller words the reply from the ledger — a hit list alone can't
     * tell the model whether "nothing found" means "nothing there".
     */
    public record ScanResult(List<BlockScanner.Hit> matches, Coverage coverage) {}

    private BlockSearch(UUID entityUuid, ServerLevel level, BlockPos center, int radius,
                        SectionWalk.Reader reader, String label, Consumer<Coverage> onDone) {
        this.entityUuid = entityUuid;
        this.reader = reader;
        this.label = label;
        this.onDone = onDone;
        this.walk = new SectionWalk(level, center, radius, reader);
    }

    /**
     * Register a search; the result arrives via the callback on a later tick.
     *
     * @param want how many nearest hits the caller actually needs — the stop rule's quota.
     *             Ask for what you will use: a bigger number walks further to prove itself.
     * @return a handle for {@link #cancel(int)}, per SEARCH rather than per companion —
     *         one pet can have several lookups in flight at once, and abandoning one must not
     *         silence the others.
     */
    public static int start(UUID entityUuid, ServerLevel level, BlockPos center, int radius, int want,
                            Set<Block> targets, Consumer<ScanResult> onDone) {
        TargetReader reader = new TargetReader(level.dimension(), center, radius, want, targets);
        return enqueue(new BlockSearch(entityUuid, level, center, radius, reader, describe(targets),
                coverage -> onDone.accept(new ScanResult(reader.matches, coverage))));
    }

    /**
     * Count every kind of block (air excepted) inside the sphere with the nearest cell of each, walking as a search does:
     * loaded chunks only, the per-tick budget, the section cap; the result arrives via the callback on a later tick.
     */
    public static int census(UUID entityUuid, ServerLevel level, BlockPos center, int radius,
                             Consumer<BlockCensus.Result> onDone) {
        BlockCensus.Tally tally = new BlockCensus.Tally(center, radius);
        return enqueue(new BlockSearch(entityUuid, level, center, radius, tally, "census",
                coverage -> onDone.accept(tally.result(coverage))));
    }

    private static int enqueue(BlockSearch job) {
        JOBS.add(job);
        return job.id;
    }

    /** Abandon one search: no callback will fire. Unknown / already-finished ids are a no-op. */
    public static void cancel(int id) {
        Iterator<BlockSearch> it = JOBS.iterator();
        while (it.hasNext()) {
            BlockSearch job = it.next();
            if (job.id == id) {
                it.remove();
                job.reader.close();
                return;
            }
        }
    }

    /**
     * 要反复找这几种方块:持有期间索引由方块变更钩子保持它们的缓存新鲜,每次 {@link #start} 读热缓存。
     * 与 {@link #release} 成对调用(计数式,可重入)。
     */
    public static void hold(ServerLevel level, Set<Block> blocks) {
        TargetIndex.register(level.dimension(), blocks);
    }

    /** 放下 {@link #hold} 的登记。 */
    public static void release(ServerLevel level, Set<Block> blocks) {
        TargetIndex.unregister(level.dimension(), blocks);
    }

    /**
     * 方块变了。<b>平台挂点,只负责让索引更热,不负责索引的对错</b>:搜索取用条目时对每一格现读现核"此刻还是不是目标",
     * 所以漏报(绕过挂点的写入)至多让新长出的目标晚一点被看见,不会交出已经不是目标的格。
     * 由 {@code ServerLevelBlockChangeMixin} 在 {@code ServerLevel.updatePOIOnBlockStateChange} 开头调。
     * 调用方保证:主线程(其他线程的调用被丢弃),{@code oldState}/{@code newState} 是这一格变化前后的状态;可以多报、不能错报方块。
     */
    public static void onBlockChange(ServerLevel level, BlockPos pos, BlockState oldState, BlockState newState) {
        TargetIndex.onBlockChange(level, pos, oldState, newState);
    }

    /** Advance all pending scans under the shared budget; periodically evict index entries of unloaded chunks. */
    public static void tick(MinecraftServer server) {
        if (!TargetIndex.isEmpty() && ++sweepTimer >= EVICT_SWEEP_TICKS) {
            sweepTimer = 0;
            TargetIndex.sweep(server);
        }
        if (JOBS.isEmpty()) return;
        List<BlockSearch> done = new ArrayList<>();
        try (SearchBudget.Slice slice = SearchBudget.slice(server)) {
            for (BlockSearch job : JOBS) {
                if (job.walk.step(server)) {
                    job.reader.finish();
                    job.walk.log(server, job.label, job.reader.outcome());
                    done.add(job);
                }
            }
        }
        // 回调在切片外跑:并进名单、回执是调用方的活,不记在搜索的账上。回调里起的下一次搜索排进名单,下一刻开始走;
        // 读法在回调之后才放手,接着找同几种方块的下一次搜索读到的还是热的索引。
        for (BlockSearch job : done) {
            JOBS.remove(job);
            job.onDone.accept(job.walk.coverage());
            job.reader.close();
        }
    }

    /**
     * 找目标方块这一种读法:每一节读索引、收球内的命中,攒够 {@code want} 个并证明它们已是最近就收工。从建出来到 {@link #close}
     * 在索引里登记着自己的目标。
     */
    private static final class TargetReader implements SectionWalk.Reader {
        private final ResourceKey<Level> dimension;
        private final BlockPos center;
        private final int radius;
        private final double radiusSq;
        private final Set<Block> targets;
        final List<BlockScanner.Hit> matches = new ArrayList<>();
        /** How far out the nearest {@code want} reach — the stop rule's whole input. */
        private final SearchGeometry.NearestBound bound;
        /** Watermark into {@link #matches} — everything below it is already in {@link #bound}. */
        private int fed;

        TargetReader(ResourceKey<Level> dimension, BlockPos center, int radius, int want, Set<Block> targets) {
            this.dimension = dimension;
            this.center = center;
            this.radius = radius;
            this.radiusSq = (double) radius * radius;
            this.targets = Set.copyOf(targets);
            this.bound = new SearchGeometry.NearestBound(want);
            TargetIndex.register(dimension, this.targets);
        }

        @Override
        public void close() {
            TargetIndex.unregister(dimension, targets);
        }

        @Override
        public boolean read(LevelChunkSection section, int chunkX, int sectionY, int chunkZ, SectionWalk.Permit permit) {
            long key = SectionPos.asLong(chunkX, sectionY, chunkZ);
            TargetIndex.SectionEntry entry = TargetIndex.cached(dimension, section, key, targets);
            if (entry == null || entry.saturatedAny(targets)) {
                if (!permit.take()) {
                    return false;
                }
                if (entry == null) {
                    entry = TargetIndex.build(dimension, section, key);
                }
            }
            TargetIndex.collect(entry, section, chunkX, sectionY, chunkZ, targets, center, radius, radiusSq, matches);
            // Hand the hits found since the last call to the distance bound the stop rule reads.
            for (int i = fed; i < matches.size(); i++) {
                bound.offer(matches.get(i).distance());
            }
            fed = matches.size();
            return true;
        }

        @Override
        public boolean provedNearest(int ring) {
            return SearchGeometry.canStop(ring, bound);
        }

        @Override
        public boolean full() {
            return matches.size() >= MAX_COLLECT;
        }

        @Override
        public void finish() {
            matches.sort(Comparator.comparingDouble(BlockScanner.Hit::distance));
        }

        @Override
        public String outcome() {
            return matches.size() + " hit(s)"
                    + (matches.isEmpty() ? "" : String.format(", nearest %.1f", matches.get(0).distance()));
        }
    }

    /** {@code iron_ore} for one target, {@code iron_ore+1} for a set — one log line, not a list. */
    private static String describe(Set<Block> targets) {
        Iterator<Block> it = targets.iterator();
        if (!it.hasNext()) return "nothing";
        String first = BuiltInRegistries.BLOCK.getKey(it.next()).getPath();
        return targets.size() > 1 ? first + "+" + (targets.size() - 1) : first;
    }

    /** 服务器停止时清空在飞的搜索与索引(别钉住旧世界,也别让旧搜索的登记漏进新世界的计数)。 */
    private static void dropAll() {
        JOBS.clear();
        TargetIndex.dropAll();
        sweepTimer = 0;
    }
}
