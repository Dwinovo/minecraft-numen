package com.dwinovo.numen.api.entity;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.dwinovo.numen.api.permission.Action;
import com.dwinovo.numen.api.permission.ConsentItem;
import com.dwinovo.numen.api.permission.Gate;
import com.dwinovo.numen.api.permission.Permission;
import com.dwinovo.numen.api.permission.Verdict;

import net.minecraft.advancements.triggers.CriteriaTriggers;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * 一具服务端假玩家的鼠标,原版机制只此一份(同伴的是 {@link NumenPlayer#mouse})。她是服务端的身体,守的是服务端的规矩:点哪一格、
 * 哪只实体由驱动者指名,够得着就点得中,不看准星落在哪、中间隔着什么——和按协议发包的客户端一样。
 *
 * <h2>够得着</h2>
 * 只有一个出处:{@link #reaches(BlockPos)} 与 {@link #reaches(Entity)},就是原版服务端收包时查的那一条(方块是
 * {@code ServerPlayerGameMode.handleBlockBreakAction} 与 {@code ServerGamePacketListenerImpl.handleUseItemOn},实体是
 * {@code handleInteract}:眼睛到那一格、那只碰撞箱的距离在交互距离加一格之内)。够不着的这一下不按。
 *
 * <h2>左键:挖</h2>
 * 送到服务端的,是真客户端的包到了服务端之后走的同一个入口——挖掘经 {@code handlePlayerAction}。第一下送 START:秒破的方块与创造
 * 模式当场碎;其余每刻累加原版的 {@code getDestroyProgress},到 1 送 STOP,服务端按它自己的钟确认后挖掉。挖要花多久是服务端算的;
 * 碎掉之后下一刻就能挖下一格。手上的东西换了就从头挖;原地变了的(修补附魔吸经验改了耐久)还是同一件,不重开。换了一格挖,或松开
 * ({@link #release})进度清零。
 *
 * <p>送了 STOP 之后只看眼前这一格,不问服务端的记账:服务端进度不够、挂成延迟破坏时方块还在,键还按着,同一格从 0 接着累进度,不再送
 * START,累满再送一次 STOP;服务端按从第一次 START 起走过的刻数判第二次 STOP。所以这里:方块没了(不管是哪一头挖掉的)就是挖掉了;
 * 方块还在就同一格从 0 再挖一轮;第二轮挖满、第二次 STOP 之后方块还在,才以 {@link Refusal#SERVER} 收场。不数刻:服务端的钟走得
 * 快慢不一。
 *
 * <h2>右键:用</h2>
 * 正在挖时不按;每只手(主手先)先试指名的那一格方块({@code handleUseItemOn} 的同一套检查之后调 {@code useItemOn})或那只实体
 * ({@code interact}、{@code interactOn})——没吃掉再用手里的东西({@code useItem})。点格子、点实体、只用手里的东西是同一个右键、
 * 同一种结果({@link Use.Pressed}):点中的那一格与它面前那一格(各连同上下一格,门的另一半在那里)哪几格变了,以及这一下有没有打开
 * 一个界面。吃喝、拉弓、举盾是同一个键按住:按下去({@link #use}、{@link #useItem})开始用,松开是 {@link #stopUse}。
 *
 * <p>右键一格要给一个面(放东西落在哪、点的是按钮的哪一侧由它定):驱动者指名了就用它;没指名用这一格朝着她眼睛的那一面
 * ({@link Faces#toward},站在那儿的人会点的那一面)。这一下落成什么只在 {@link #aim} 一处定。
 *
 * <h2>物品自己的那条视线</h2>
 * 桶倒水、舀水是物品在服务端自己沿她的视线打的一条线({@code Item.getPlayerPOVHitResult}),不是点哪一格:它落在哪问
 * {@link #itemRayOn},要它落在哪一格先用 {@link Look} 转过去。
 *
 * <h2>权限</h2>
 * 身体是同伴({@link NumenPlayer})时,每一下动手之前先过权限层,这是关卡长在身体上、谁驱动她都绕不开的地方:左键换到新的一格时问
 * "能不能拆这一格"、打实体时问"能不能打它",右键手上的东西会对世界做的事({@link ClickActions},谁认得那种物品谁来说)逐件问,再问"能不能用这一格或这只实体";
 * 手真正去用手里那件东西的那一下(对着空气,或点的方块、实体没吃掉落到物品自用)问"能不能用手里的东西"。不许就不动手,交回
 * 裁决本身当理由;要问主人时鼠标停下,交回要问的那一条({@link Refusal.Asks}),由驱动者决定怎么问。不是同伴的普通假玩家照原版,
 * 不过权限层。服务端自己退回的挖掘如实报成被拒({@link Refusal#SERVER}),那是身体汇报,不是权限裁决。
 *
 * <p>只在世界所在的线程上调用。类不是 final:测试可以派生一个包在身体的鼠标外面看它做了什么。
 */
public class Mouse {

    /** 服务端没让这一下落地(挖了没碎、放了没落下)。 */
    public sealed interface Refusal {

        /** 动手之前权限层说不许。 */
        record Denied(Verdict verdict) implements Refusal {}

        /** 动手之前权限层说要问主人:裁决连同要问的那一条。 */
        record Asks(Verdict verdict, ConsentItem item) implements Refusal {}

        /**
         * 服务端把这一下退回来了(别的模组取消了破坏或放置、出生点保护、冒险模式)。挖了没碎由鼠标自己认出来;右键只报变了什么,
         * 放没放下去由驱动者认:它核过这一块能落在那里,按下去世界没变,就是这一种。
         */
        record Server() implements Refusal {}

        /** 服务端退回的那一种。 */
        Refusal SERVER = new Server();

        /** 这件事过权限层:放行为 null;不许是裁决本身;要问是连同要问的那一条。鼠标与直接写一格({@link BlockWriter})是同一套。 */
        static Refusal of(Gate gate, ServerLevel level, Action action) {
            Verdict verdict = gate.judgeLive(action, level);
            return switch (verdict.tier()) {
                case ALLOW -> null;
                case DENY -> new Denied(verdict);
                case ASK -> new Asks(verdict, gate.consentItem(action, verdict));
            };
        }

        /** 权限层的裁决;服务端退回的不是权限层的话,为 null。 */
        default Verdict verdict() {
            return switch (this) {
                case Denied denied -> denied.verdict();
                case Asks asks -> asks.verdict();
                case Server server -> null;
            };
        }
    }

    /** 左键按住这一刻的结果。 */
    public sealed interface Strike {

        /** 按下去了,还在挖。 */
        record Swinging() implements Strike {}

        /** 碎了:{@code pos} 这一格原来是 {@code before}。 */
        record Broke(BlockPos pos, BlockState before) implements Strike {}

        /** 没让挖。 */
        record Refused(BlockPos pos, Refusal reason) implements Strike {}

        /** 指名的那一格够不着({@link Mouse#reaches(BlockPos)}),这一下没按;在挖的那一格已经放下。 */
        record Missed() implements Strike {}

        Strike SWINGING = new Swinging();
        Strike MISSED = new Missed();
    }

    /** 右键这一下的结果。 */
    public sealed interface Use {

        /** 正在挖,或指名的那一格、那只实体够不着:这一下没按。 */
        record Waiting() implements Use {}

        /**
         * 按了。
         *
         * @param answer  游戏对这一下交回的话
         * @param changes 点中的那一格与它面前那一格(各连同上下一格)里,变了的格
         * @param opened  这一下打开了一个界面(箱子、熔炉、交易、模组机器)
         */
        record Pressed(Answer answer, List<Change> changes, boolean opened) implements Use {

            public Pressed {
                changes = List.copyOf(changes);
            }
        }

        /** 没让按。 */
        record Refused(BlockPos pos, Refusal reason) implements Use {}

        /**
         * 右键按下去之后游戏交回的话:方块、实体、手里的东西各自对这一下的答复({@link InteractionResult}),两只手、几条路问下来归成一个。
         * 这是被点的东西自己说的,不是比对世界得出的;它说接了,不等于世界里一定留下了看得见的变化。
         */
        enum Answer {
            /** 有一样接了这一下。 */
            TAKEN,
            /** 没有谁接下,其中有的说做不成(方块放不下、桶倒不出)。 */
            FAILED,
            /** 谁都没理这一下。 */
            IGNORED
        }

        Use WAITING = new Waiting();
    }

    /** 一格从 {@code before} 变成了 {@code after}。 */
    public record Change(BlockPos pos, BlockState before, BlockState after) {}

    private final ServerPlayer body;
    private final ClientPackets packets;
    private int sequence;
    /** 正在挖的那一格;没在挖为 null。 */
    private BlockPos destroying;
    /** 开挖时手上那一叠本身(不是副本)。 */
    private ItemStack destroyingItem = ItemStack.EMPTY;
    private float progress;
    /** 正在挖的那一格送过一次 STOP、方块还在时,那一格与送 STOP 时的方块;没送过为 null。 */
    private BlockPos stopped;
    private BlockState stoppedState;

    public Mouse(ServerPlayer body) {
        this.body = body;
        this.packets = new ClientPackets(body);
    }

    // ==================== 够得着、点哪一面 ====================

    /**
     * 她点得到这一格:原版服务端对挖掘与右键方块的包只查这一条({@code ServerPlayerGameMode.handleBlockBreakAction}、
     * {@code ServerGamePacketListenerImpl.handleUseItemOn}:眼睛到这一格的距离在方块交互距离加一格之内),不查朝向、不查中间隔着什么。
     */
    public boolean reaches(BlockPos pos) {
        return body.isWithinBlockInteractionRange(pos, 1.0);
    }

    /**
     * 她点得到这只实体:原版服务端对玩家的交互包只查这一条({@code ServerGamePacketListenerImpl.handleInteract}:眼睛到它碰撞箱的
     * 距离在交互距离加一格之内),不查准星、不查中间隔着什么。点哪一只由驱动者指名,和按协议发交互包的客户端一样。
     */
    public boolean reaches(Entity target) {
        return target.isAlive() && body.isWithinEntityInteractionRange(target.getBoundingBox(), 1.0);
    }

    /**
     * 点 {@code pos} 这一格时落成的那一下:点它的 {@code face} 面({@code null} 是这一格朝着她眼睛的那一面,{@link Faces#toward}),
     * 落在那一面上的 {@link Faces#point}。左键、右键按下去的,和驱动者按之前拿去预问权限({@link #intents})的,是这同一下。
     */
    public BlockHitResult aim(BlockPos pos, Direction face) {
        Direction side = face != null ? face : Faces.toward(body.level(), body.getEyePosition(), pos);
        return new BlockHitResult(Faces.point(body.level(), pos, side), side, pos.immutable(), false);
    }

    /**
     * 手里的东西在空中右键时自己沿视线打的那一条,照原版 {@code Item.getPlayerPOVHitResult}(桶倒水、舀水就用它):从眼睛沿视线
     * 打方块交互距离,按方块轮廓,液体按 {@code fluid} 的规矩算不算;不看实体。这是物品在服务端自己做的事,身体朝哪儿看它就打向哪儿。
     */
    public static BlockHitResult itemRay(ServerPlayer body, ClipContext.Fluid fluid) {
        Vec3 eye = body.getEyePosition();
        Vec3 end = eye.add(body.calculateViewVector(body.getXRot(), body.getYRot()).scale(body.blockInteractionRange()));
        return body.level().clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, fluid, body));
    }

    /** 手里的东西沿视线自己打的那一条({@link #itemRay})正落在 {@code pos} 这一格上时交出那一下;否则为 null。桶要倒、要舀的是哪一格,问它。 */
    public BlockHitResult itemRayOn(ClipContext.Fluid fluid, BlockPos pos) {
        BlockHitResult hit = itemRay(body, fluid);
        return hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(pos) ? hit : null;
    }

    // ==================== 左键 ====================

    /** 左键正按在某一格上(包括送过一次 STOP、方块还在的那一格)。 */
    public boolean digging() {
        return pressing() != null;
    }

    /** 正挖着的那一格已经挖了多少,满 1 碎掉;没在挖是 0。 */
    public float progress() {
        return progress;
    }

    /**
     * 正在挖的那一格送过一次 STOP、方块还在:它随时可能没了(服务端挂着的延迟破坏走完),也可能要再挖一轮。这时只该接着调
     * {@link #dig},看它报挖掉了、还在挖,还是没让挖。
     */
    public boolean stopSent() {
        return stopped != null;
    }

    /** 左键正按在哪一格上(包括送过一次 STOP、方块还在的那一格);没按为 null。 */
    public BlockPos pressing() {
        return destroying;
    }

    /**
     * 按住左键,这一刻挖 {@code target} 这一格。换了一格就从头挖;挖到那一格碎掉为止要按住好几刻,中间松开({@link #release})进度清零。
     * 够不着({@link #reaches(BlockPos)})这一下不按({@link Strike.Missed})。
     */
    public Strike dig(BlockPos target) {
        ServerLevel level = body.level();
        if (stopped != null && level.getBlockState(stopped) != stoppedState) {
            // 送过 STOP 的那一格没了:挖掉了
            BlockPos pos = stopped;
            BlockState before = stoppedState;
            forget();
            return new Strike.Broke(pos, before);
        }
        if (!reaches(target)) {
            release();
            return Strike.MISSED;
        }
        BlockHitResult hit = aim(target, null);
        BlockPos pos = hit.getBlockPos();
        if (!pos.equals(pressing())) {
            Refusal refusal = firstRefusal(intents(hit, true));
            if (refusal != null) {
                release();
                return new Strike.Refused(pos, refusal);
            }
        }
        Direction face = hit.getDirection();
        BlockState state = level.getBlockState(pos);
        if (body.gameMode.isCreative()) {
            packets.punch();
            send(ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK, pos, face);
            return landed(level, pos, state);
        }
        if (destroying == null || !destroying.equals(pos)
                || !ItemStack.isSameItemSameComponents(body.getMainHandItem(), destroyingItem)) {
            return start(level, pos, face, state);
        }
        if (state.isAir()) {
            forget();
            return Strike.SWINGING;
        }
        progress += state.getDestroyProgress(body, level, pos);
        packets.punch();
        if (progress < 1.0F) {
            return Strike.SWINGING;
        }
        progress = 0;
        send(ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK, pos, face);
        if (level.getBlockState(pos) != state) {
            forget();
            return new Strike.Broke(pos, state);
        }
        if (stopped != null) {
            // 第二轮挖满、第二次 STOP 之后还在:没让挖
            forget();
            return new Strike.Refused(pos, Refusal.SERVER);
        }
        // 方块还在(服务端挂成了延迟破坏):还按在这一格上,同一格从 0 再挖一轮
        stopped = pos;
        stoppedState = state;
        return Strike.SWINGING;
    }

    /** 这一格挖完了(挖掉了或没让挖):不再按在它上面。 */
    private void forget() {
        destroying = null;
        progress = 0;
        stopped = null;
        stoppedState = null;
    }

    /** 第一下:换了目标就先放下旧的,再送 START;秒破的当场碎,否则开始累加进度。 */
    private Strike start(ServerLevel level, BlockPos pos, Direction face, BlockState state) {
        release();
        packets.punch();
        boolean instant = !state.isAir() && state.getDestroyProgress(body, level, pos) >= 1.0F;
        send(ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK, pos, face);
        if (instant) {
            return landed(level, pos, state);
        }
        destroying = pos;
        destroyingItem = body.getMainHandItem();
        progress = 0;
        return Strike.SWINGING;
    }

    /** 当场该碎的那一下落没落地。 */
    private static Strike landed(ServerLevel level, BlockPos pos, BlockState before) {
        return level.getBlockState(pos) != before
                ? new Strike.Broke(pos, before)
                : new Strike.Refused(pos, Refusal.SERVER);
    }

    /**
     * 松开左键:正在挖的那一格放下,进度清零。没在挖时什么也不做。只在第一轮里(送 STOP 之前)送 ABORT;送过 STOP 之后服务端那头
     * 已不在"破坏中",松手不再送。
     */
    public void release() {
        if (destroying != null && stopped == null) {
            send(ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK, destroying, Direction.DOWN);
            body.resetAttackStrengthTicker();
        }
        forget();
    }

    /** 这一个动作经服务端收包的入口送进去。 */
    private void send(ServerboundPlayerActionPacket.Action action, BlockPos pos, Direction face) {
        packets.playerAction(action, pos, face, ++sequence);
    }

    /** 左键打一下指名的实体的结果。 */
    public sealed interface Blow {

        /** 打下去了。 */
        record Landed(Entity target) implements Blow {}

        /** 没让打。 */
        record Refused(Entity target, Refusal reason) implements Blow {}

        /** 指名的那一只够不着({@link Mouse#reaches(Entity)}),这一下没出手。 */
        record Missed() implements Blow {}

        Blow MISSED = new Missed();
    }

    /**
     * 左键打 {@code target}:原版的一次攻击(伤害、冷却、横扫、击退都是原版的,冷却由原版的攻击计时器管,驱动者自己挑什么时候出手)。
     * 够不着({@link #reaches(Entity)})这一下不算出手。疾跑会让原版取消暴击判定,所以出手前停跑。身体是同伴时先过权限层。
     */
    public Blow attack(Entity target) {
        if (!reaches(target)) {
            return Blow.MISSED;
        }
        EntityHitResult hit = new EntityHitResult(target);
        Refusal refusal = firstRefusal(intents(hit, true));
        if (refusal != null) {
            return new Blow.Refused(target, refusal);
        }
        body.setSprinting(false);
        body.attack(target);
        packets.punch();
        return new Blow.Landed(target);
    }

    // ==================== 右键 ====================

    /**
     * 右键 {@code pos} 这一格的 {@code face} 面({@code null}:朝着她眼睛的那一面,见 {@link #aim}):够得着
     * ({@link #reaches(BlockPos)})就按在它上面,够不着这一下不按。
     *
     * @param itemFallthrough 这一格没吃掉这一下时,同一次按键落到手里的东西自用(桶找水、船找水面、掷物出手都住在那条路上);
     *                        驱动者拿它挡身体约束物品(手里是食物、末影珍珠时点了块石头别把她自己喂了)
     */
    public Use use(BlockPos pos, Direction face, boolean itemFallthrough) {
        if (digging() || !reaches(pos)) {
            return Use.WAITING;
        }
        BlockHitResult hit = aim(pos, face);
        for (Action action : intents(hit, false)) {
            Refusal refusal = refusal(action);
            if (refusal != null) {
                return new Use.Refused(action.pos() != null ? action.pos() : hit.getBlockPos(), refusal);
            }
        }
        return press(hit, itemFallthrough, null);
    }

    /**
     * 右键 {@code target} 这只实体:够得着({@link #reaches(Entity)})就按在它身上,够不着这一下不按。
     *
     * @param itemFallthrough 同 {@link #use(BlockPos, Direction, boolean)}
     * @param at              相对实体位置的点:真客户端右键实体先发 {@code INTERACT_AT}(实体上被点中的那一点;盔甲架摆装备取装备
     *                        读的是它),没被吃掉才发 {@code INTERACT}。{@code null} 就不发前一个
     */
    public Use use(Entity target, boolean itemFallthrough, Vec3 at) {
        if (digging() || !reaches(target)) {
            return Use.WAITING;
        }
        EntityHitResult hit = new EntityHitResult(target);
        for (Action action : intents(hit, false)) {
            Refusal refusal = refusal(action);
            if (refusal != null) {
                return new Use.Refused(action.pos() != null ? action.pos() : target.blockPosition(), refusal);
            }
        }
        return press(hit, itemFallthrough, at);
    }

    /**
     * 只用手里的东西,不点哪一格、哪只实体(吃、喝、拉弓、掷出去):主手先试,不成再用副手,和原版右键点向空气同一个顺序。
     */
    public Use useItem() {
        if (digging()) {
            return Use.WAITING;
        }
        return press(BlockHitResult.miss(body.getEyePosition(), Direction.UP, body.blockPosition()), true, null);
    }

    /** 松开右键:还在用的东西(拉着的弓)放开。没在用时什么也不做。 */
    public void stopUse() {
        if (body.isUsingItem()) {
            body.releaseUsingItem();
        }
    }

    /** 两个键都松开:挖掘进度清零、右键放开。 */
    public void releaseAll() {
        release();
        stopUse();
    }

    private Use press(HitResult hit, boolean itemFallthrough, Vec3 at) {
        ServerLevel level = body.level();
        AbstractContainerMenu menuBefore = body.containerMenu;
        BlockHitResult block = hit instanceof BlockHitResult b && hit.getType() == HitResult.Type.BLOCK ? b : null;
        Entity entity = hit instanceof EntityHitResult e ? e.getEntity() : null;
        Map<BlockPos, BlockState> before = block == null ? Map.of() : around(level, block);
        Use.Answer answer = Use.Answer.IGNORED;
        for (InteractionHand hand : InteractionHand.values()) {
            ItemStack stack = body.getItemInHand(hand);
            if (!stack.isItemEnabled(level.enabledFeatures())) {
                break;
            }
            if (block != null) {
                InteractionResult onBlock = useItemOn(level, stack, hand, block);
                if (onBlock.consumesAction()) {
                    answer = Use.Answer.TAKEN;
                    break;
                }
                if (onBlock == InteractionResult.FAIL) {
                    answer = Use.Answer.FAILED;
                    break;
                }
            } else if (entity != null && useOnEntity(entity, hand, at != null ? at : hit.getLocation().subtract(entity.position()))) {
                answer = Use.Answer.TAKEN;
                break;
            }
            if ((itemFallthrough || (block == null && entity == null)) && !stack.isEmpty()) {
                // 她的手真正去用手里这件东西的那一下:对着空气,或点的方块、实体没吃掉落到物品自用;只在这儿问
                Refusal held = refusal(Action.useItem(stack.getItem()));
                if (held != null) {
                    return new Use.Refused(block != null ? block.getBlockPos()
                            : entity != null ? entity.blockPosition() : body.blockPosition(), held);
                }
                InteractionResult onItem = useItem(level, stack, hand);
                if (onItem.consumesAction()) {
                    answer = Use.Answer.TAKEN;
                    break;
                }
                if (onItem == InteractionResult.FAIL) {
                    answer = Use.Answer.FAILED;
                }
            }
        }
        List<Change> changes = new ArrayList<>();
        before.forEach((pos, was) -> {
            BlockState now = level.getBlockState(pos);
            if (now != was) {
                changes.add(new Change(pos, was, now));
            }
        });
        boolean opened = body.containerMenu != menuBefore && body.containerMenu != body.inventoryMenu;
        return new Use.Pressed(answer, changes, opened);
    }

    /**
     * 原版 {@code handleUseItemOn} 在调 {@code useItemOn} 之前的检查:不在建筑高度之上、世界许这具身体动它。够不够得着在按之前
     * 问过({@link #reaches(BlockPos)}),点的位置是 {@link #aim} 取在那一面上的。
     */
    private InteractionResult useItemOn(ServerLevel level, ItemStack stack, InteractionHand hand, BlockHitResult hit) {
        BlockPos pos = hit.getBlockPos();
        body.resetLastActionTime();
        if (pos.getY() > level.getMaxY() || !level.mayInteract(body, pos)) {
            return InteractionResult.PASS;
        }
        SwingAnimation animation = stack.getInteractAnimation();
        InteractionResult result = body.gameMode.useItemOn(body, level, stack, hand, hit);
        if (result.consumesAction()) {
            CriteriaTriggers.ANY_BLOCK_USE.trigger(body, pos, stack.copy());
        }
        swing(result, hand, animation);
        return result;
    }

    /**
     * 右键一只实体(动物、村民、盔甲架、物品展示框、拴绳):它吃掉了这一下为 true。{@code at} 是点中的那一点(相对实体的位置):
     * 原版客户端只发一个带着这一点的交互,服务端的 {@code interactOn} 先问实体自己(盔甲架按点中的高度取放装备),没吃掉再问手里的东西。
     */
    private boolean useOnEntity(Entity entity, InteractionHand hand, Vec3 at) {
        return body.interactOn(entity, hand, at).consumesAction();
    }

    /** 用手里的东西({@code useItem}),交回它的答复。 */
    private InteractionResult useItem(ServerLevel level, ItemStack stack, InteractionHand hand) {
        SwingAnimation animation = stack.getInteractAnimation();
        InteractionResult result = body.gameMode.useItem(body, level, stack, hand);
        swing(result, hand, animation);
        return result;
    }

    /**
     * 右键之后挥手,照原版服务端:结果说该挥就按物品的交互动作挥,并把攻击蓄力清零;客户端已经自己挥过的({@code PREDICTED})
     * 只挥给看着她的人。{@code animation} 取自用之前的那一叠(用完可能就没了)。
     */
    private void swing(InteractionResult result, InteractionHand hand, SwingAnimation animation) {
        if (result instanceof InteractionResult.Success success && success.shouldSwing()) {
            body.swingAndResetAttackStrength(hand, animation, success.swingSource() != InteractionResult.SwingSource.PREDICTED);
        }
    }

    /** 右键可能改到的几格:点中的那一格、它面前那一格,各连同上下一格。 */
    private static Map<BlockPos, BlockState> around(ServerLevel level, BlockHitResult hit) {
        Map<BlockPos, BlockState> out = new LinkedHashMap<>();
        for (BlockPos center : new BlockPos[] {hit.getBlockPos(), hit.getBlockPos().relative(hit.getDirection())}) {
            for (int dy = -1; dy <= 1; dy++) {
                BlockPos pos = center.offset(0, dy, 0).immutable();
                out.putIfAbsent(pos, level.getBlockState(pos));
            }
        }
        return out;
    }

    // ==================== 权限 ====================

    /**
     * 这一下按在 {@code hit} 上会做的事,权限层按它们裁决——鼠标在动手那一刻问的,驱动者在受理前预问的(任务要问主人、要先站定)是
     * 同一张单,权限的判据只此一处:
     * 左键是挖那一格方块或打那只实体;右键按在方块上({@link #aim} 落成的那一下),两只手里的东西各问一圈"这一下会做什么"
     * ({@link ClickActions#of},今天说出来的都是放置),再用那一格方块;右键按在实体上是用那只实体。没按在什么上,没有要问的。
     */
    public List<Action> intents(HitResult hit, boolean left) {
        if (hit instanceof BlockHitResult block && hit.getType() == HitResult.Type.BLOCK) {
            BlockPos pos = block.getBlockPos();
            BlockState state = body.level().getBlockState(pos);
            if (left) {
                return List.of(Action.breakBlock(pos, state));
            }
            List<Action> out = new ArrayList<>();
            for (InteractionHand hand : InteractionHand.values()) {
                out.addAll(ClickActions.of(body, block, body.getItemInHand(hand)));
            }
            out.add(Action.useBlock(pos, state));
            return out;
        }
        if (hit instanceof EntityHitResult entity) {
            return List.of(left ? Action.attack(entity.getEntity()) : Action.useEntity(entity.getEntity()));
        }
        if (left) {
            return List.of();
        }
        // 对着空气右键:两只手里的东西自用,和 press 在手上问的是同一件事
        List<Action> out = new ArrayList<>();
        for (InteractionHand hand : InteractionHand.values()) {
            ItemStack stack = body.getItemInHand(hand);
            if (!stack.isEmpty()) {
                out.add(Action.useItem(stack.getItem()));
            }
        }
        return out;
    }

    /** 这几件事里第一件没放行的:不许、要问;都放行为 null。 */
    private Refusal firstRefusal(List<Action> actions) {
        for (Action action : actions) {
            Refusal refusal = refusal(action);
            if (refusal != null) {
                return refusal;
            }
        }
        return null;
    }

    /** 这一下过权限层:放行(或身体不是同伴,不过权限层)为 null;拒绝是裁决;要问是连同要问的那一条。 */
    private Refusal refusal(Action action) {
        if (!(body instanceof NumenPlayer companion)) {
            return null;
        }
        return Refusal.of(Permission.gateFor(companion), companion.level(), action);
    }
}
