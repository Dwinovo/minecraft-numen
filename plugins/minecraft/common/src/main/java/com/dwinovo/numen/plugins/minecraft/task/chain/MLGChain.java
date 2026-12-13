package com.dwinovo.numen.plugins.minecraft.task.chain;

import com.dwinovo.numen.plugins.minecraft.act.Interaction;
import com.dwinovo.numen.plugins.minecraft.WorkProfile;
import com.dwinovo.numen.plugins.minecraft.nav.Trip;
import com.dwinovo.numen.api.task.Activity;
import com.dwinovo.numen.api.task.BodyHold;
import com.dwinovo.numen.api.task.ReflexAccount;
import com.dwinovo.numen.api.task.Task;
import com.dwinovo.numen.api.task.TaskState;
import com.dwinovo.numen.plugins.minecraft.task.survival.SurvivalDecisions;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.entity.Stacks;
import net.minecraft.core.BlockPos;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.LiquidBlockContainer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * 摔落自救:掉得够快就在落点铺一摊水(或者垫一块软方块),落进去之后<b>把水收回来</b>。
 *
 * <h2>两个阶段,一条链</h2>
 * <pre>
 * 正在摔        → 瞄准落点、够得着就倒水
 * 落进自己的水  → 换空桶、瞄住那格、收回来
 * </pre>
 * 收水必须留在同一条链里:桶是消耗品,放完不收就只能救一次。而它压过一切(这条链在最前),
 * 所以窗口卡死在 {@link #RECLAIM_TICKS} ——装桶、看向、点右键统共三五刻,到点无条件放手。
 *
 * <h2>够不够得着由桶自己说</h2>
 * 放水和收水都先按<b>原版 {@code BucketItem} 那条射线</b>问一次(身体的鼠标
 * {@link com.dwinovo.numen.api.entity.Mouse#itemRayOn}):从眼睛沿视线打 {@code blockInteractionRange}。够得着才点,
 * 而且必须真的瞄在那一格上 —— 判据与真正执行的是同一条射线,不会出现"以为够得着、
 * 点下去什么也没发生"。
 *
 * <h2>探落点用五条射线</h2>
 * 她的碰撞箱宽 0.6,单一条竖直射线会从格缝里漏下去。中心加四角各打一条、取最近的那个落点,
 * 边缘擦着掉也找得到。横向漂移不用外推:每刻重探一次,而临放水时她离地只剩一两刻,
 * 那点位移还在碰撞箱以内。
 */
public final class MLGChain implements Task, com.dwinovo.numen.api.task.reflex.Reflex {

    /** 向下探地的最大深度。 */
    private static final double PROBE_DEPTH = 40.0;

    /**
     * 放完水之后收桶的窗口(刻)。这条链压过自卫、脱困等一切,所以窗口只够动作本身:
     * 装桶、转头、点一下右键。到点就放手,免得水流走了她还锁着身体不放。
     */
    private static final int RECLAIM_TICKS = 20;

    /** 刚倒下去的那摊水在哪一格;没放过水则 null。 */
    private BlockPos placed;
    /** 收桶窗口的倒计时。 */
    private int reclaimTicks;

    /** 这一回独占身体开始的游戏刻;-1 = 没在独占。 */
    private long heldSince = -1;
    /** 这一回救下自己用的是什么(说给模型的),还没用上则 null。 */
    private String savedWith;

    public MLGChain() {
    }

    @Override
    public boolean canRun(NumenPlayer companion) {
        if (WorkProfile.of(companion).fearless()) {
            return false;
        }
        boolean run = falling(companion) || reclaiming(companion);
        if (!run && heldSince >= 0) {
            finished(companion);
        }
        return run;
    }

    /**
     * 正在快速下落,而且身上有能救自己的东西。在走的路线里计划好的坠落不算:落差与接住的办法寻路规划时已经算过、
     * 执行时自己接,这条链只接计划外的。
     */
    private static boolean falling(NumenPlayer companion) {
        Trip trip = Trip.current(companion);
        if (trip != null && trip.plannedFall()) {
            return false;
        }
        boolean grounded = companion.onGround() || companion.isInWater()
                || companion.isSwimming() || companion.onClimbable();
        boolean canSave = carries(companion, Items.WATER_BUCKET) || softBlock(companion) != null;
        return SurvivalDecisions.mlgTriggered(grounded,
                companion.getDeltaMovement().y, canSave);
    }

    /** 水还在那儿、手上有空桶、窗口没到点 —— 该去收。 */
    private boolean reclaiming(NumenPlayer companion) {
        if (placed == null || reclaimTicks <= 0) {
            return false;
        }
        if (!carries(companion, Items.BUCKET) || carries(companion, Items.WATER_BUCKET)) {
            return false;   // 没空桶可装,或者已经收到手了
        }
        BlockState state = companion.level().getBlockState(placed);
        return state.getFluidState().getType() == Fluids.WATER
                && state.getFluidState().isSource();
    }

    @Override
    public TaskState tick(NumenPlayer companion) {
        if (heldSince < 0) {
            heldSince = companion.level().getGameTime();
        }
        if (falling(companion)) {
            return clutch(companion);
        }
        if (placed != null) {
            if (--reclaimTicks <= 0 || !reclaiming(companion)) {
                placed = null;
                return TaskState.RUNNING;
            }
            return reclaim(companion);
        }
        return TaskState.RUNNING;
    }

    /** 摔落中:瞄住落点,够得着就倒水/垫块。 */
    private TaskState clutch(NumenPlayer companion) {
        BlockPos ground = groundBelow(companion);
        if (ground == null) {
            companion.setXRot(90.0f);   // 底下四十格没东西:先朝下候着
            return TaskState.RUNNING;
        }
        companion.look().at(Vec3.atCenterOf(ground));

        BlockHitResult aim = companion.mouse().itemRayOn(ClipContext.Fluid.NONE, ground);
        if (aim == null) {
            return TaskState.RUNNING;   // 还够不着,或者这一刻没瞄准 —— 下一刻更近
        }

        // 下界的水一倒就蒸发,倒下去只是白扔一个桶。
        if (!companion.level().environmentAttributes().getValue(
                        net.minecraft.world.attribute.EnvironmentAttributes.WATER_EVAPORATES, companion.blockPosition())
                && carries(companion, Items.WATER_BUCKET)) {
            companion.hotbar().grip(Stacks.Which.of(Items.WATER_BUCKET));
            placed = waterLandsAt(companion, aim);
            reclaimTicks = RECLAIM_TICKS;
            Interaction.useInAir(companion, Interaction.Timing.once()).tick();
            savedWith = "a water bucket";
            return TaskState.RUNNING;
        }
        net.minecraft.world.item.Item block = softBlock(companion);
        if (block != null) {
            companion.hotbar().grip(Stacks.Which.of(block));
            Interaction.useBlock(companion, aim).tick();
            savedWith = "a soft block";
        }
        return TaskState.RUNNING;
    }

    /** 落进自己那摊水:等沉稳了,换空桶把水收回来。 */
    private TaskState reclaim(NumenPlayer companion) {
        if (companion.getDeltaMovement().y < SurvivalDecisions.MLG_SETTLED_SPEED) {
            return TaskState.RUNNING;   // 还在往水里沉,等停稳再收
        }
        companion.look().at(Vec3.atCenterOf(placed));
        // 空桶那条射线是认水源的(SOURCE_ONLY),和满桶那条不是同一种。
        if (companion.mouse().itemRayOn(ClipContext.Fluid.SOURCE_ONLY, placed) == null) {
            return TaskState.RUNNING;
        }
        if (carries(companion, Items.BUCKET)) {
            companion.hotbar().grip(Stacks.Which.of(Items.BUCKET));
            Interaction.useInAir(companion, Interaction.Timing.once()).tick();
        }
        return TaskState.RUNNING;
    }

    @Override
    public BodyHold hold(NumenPlayer companion) {
        return heldSince < 0 ? null : new BodyHold(id(), "Your body is breaking a fall on its own.",
                Activity.of("numen_minecraft.activity.fall_save"), heldSince);
    }

    /** 落地、水收完:这一回放手,把账交出去。 */
    private void finished(NumenPlayer companion) {
        BodyHold held = hold(companion);
        String how = savedWith == null ? "" : " and broke it with " + savedWith;
        heldSince = -1;
        savedWith = null;
        ReflexAccount.finished(companion, held, "down", Activity.of("numen_minecraft.reflex.landed"),
                "Your body braced for a fall on its own" + how + ".");
    }

    @Override
    public void stop(NumenPlayer companion, StopReason why) {
        companion.setXRot(0.0f);   // stop staring straight down; the resumed task re-aims as needed
        placed = null;
        reclaimTicks = 0;
        if (why == StopReason.BODY_GONE) {
            heldSince = -1;   // 身体没了:这一回不记账,死讯里有
            savedWith = null;
        }
    }

    @Override
    public String name() {
        return "mlg";
    }

    // ---- Reflex roster paperwork (constitution §6) ----

    @Override
    public String id() {
        return name();
    }

    @Override
    public String describe() {
        return "falling from a height you save yourself with a water bucket or a soft block, and take the water back after landing";
    }

    /** 水会落在哪一格 —— 与 {@code BucketItem.use} 同一个算法(可含水的方块就地灌,否则贴面)。 */
    private static BlockPos waterLandsAt(NumenPlayer companion, BlockHitResult hit) {
        BlockState state = companion.level().getBlockState(hit.getBlockPos());
        return state.getBlock() instanceof LiquidBlockContainer
                ? hit.getBlockPos() : hit.getBlockPos().relative(hit.getDirection());
    }

    /**
     * 她会砸到的那一格。碰撞箱中心加四角各打一条竖直射线,取最近的那个 —— 单一条会从
     * 格缝里漏下去,而擦着边掉正是最需要救的那种。
     */
    private static BlockPos groundBelow(NumenPlayer companion) {
        AABB box = companion.getBoundingBox();
        double y = companion.getY();
        Vec3[] origins = {
                new Vec3(companion.getX(), y, companion.getZ()),
                new Vec3(box.minX, y, box.minZ), new Vec3(box.maxX, y, box.minZ),
                new Vec3(box.minX, y, box.maxZ), new Vec3(box.maxX, y, box.maxZ),
        };
        BlockPos best = null;
        double bestDrop = Double.MAX_VALUE;
        for (Vec3 from : origins) {
            BlockHitResult hit = companion.level().clip(new ClipContext(
                    from, from.add(0.0, -PROBE_DEPTH, 0.0),
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, companion));
            if (hit.getType() != HitResult.Type.BLOCK) {
                continue;
            }
            double drop = y - hit.getLocation().y;
            if (drop < bestDrop) {
                bestDrop = drop;
                best = hit.getBlockPos();
            }
        }
        return best;
    }

    /** 身上(主背包或副手)带着 {@code item}。 */
    private static boolean carries(NumenPlayer companion, net.minecraft.world.item.Item item) {
        Inventory inv = companion.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            if (inv.getItem(i).is(item)) return true;
        }
        return false;
    }

    /** A placeable fall-dampening block (hay / slime) she carries, or null. */
    private static net.minecraft.world.item.Item softBlock(NumenPlayer companion) {
        Inventory inv = companion.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (s.is(Items.HAY_BLOCK) || s.is(Items.SLIME_BLOCK)) return s.getItem();
        }
        return null;
    }
}
