package com.dwinovo.numen.plugins.minecraft.pathing.world;

import java.util.EnumSet;
import java.util.Set;

import com.dwinovo.numen.api.block.Touch;
import com.dwinovo.numen.api.block.Touches;

import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.FluidState;

/**
 * 碰撞箱表达不了的语义:一格是什么,而不是它占多大地方。能不能站、能不能过、要不要跳一律由碰撞箱推导
 * ({@link Footing}、{@link Clearance}、{@link Stepping}),不进这里;这里只回答几何回答不了的事——身体泡进去会怎样、
 * 碰了会怎样、能不能被身体改变。
 *
 * <p>一格可以同时是几种({@link Kind}):被水淹的梯子既是水又可攀爬,岩浆既是岩浆又是危险。多数种类只由方块状态决定,
 * 按状态缓存;流水与"开着的活板门接在梯子上"要看邻格,按坐标现算。
 *
 * <p>碰撞箱随世界或身体变化的方块也在这里点明({@link #dynamicCollision}),几何那几个类据此对它们不走缓存。
 */
public final class Semantics {

    /**
     * 这个维度倒出的水当场蒸发(下界)。原版倒桶读的是环境属性 {@code water_evaporates},按位置读;它在原版里只由维度类型
     * 给定(生物群系不改它),所以这里直接读维度类型自带的那一份,搜索线程拿着快照里的这个布尔就够了,不必按格去问世界。
     */
    public static boolean waterEvaporates(net.minecraft.world.level.Level level) {
        var attribute = net.minecraft.world.attribute.EnvironmentAttributes.WATER_EVAPORATES;
        return level.dimensionType().attributes().applyModifier(attribute, attribute.defaultValue());
    }

    /** 一格的语义种类。路线规格按种类排除格子,用的就是这张表。 */
    public enum Kind {
        /** 不流动的水:源头与静止的水体,身体泡在里面不被推走。 */
        WATER,
        /**
         * 流动的水:身体会被推着走——原版算出的水流不为零的(流淌的水,也包括池边那一圈源头),以及把身体往上托、往下拽的气泡柱。
         */
        FLOWING_WATER,
        /** 岩浆,流不流都是。 */
        LAVA,
        /** 身体在里面能攀爬:{@code #minecraft:climbable},以及原版认作梯子的"开着、接在同向梯子上的活板门"。 */
        CLIMBABLE,
        /** 身体能用手打开或关上的门、栅栏门、活板门。铁门、铁活板门不在其列,它们开没开只看真实状态。 */
        DOOR,
        /** 碰了掉血、被困住或被传走:回答者说它 {@link Touch#HURTS}(原版的名单见 {@code VanillaTouch}),岩浆流体另有 {@link #LAVA}。 */
        HAZARD,
        /** 下面空了会掉下来的方块:沙子、沙砾、混凝土粉末、铁砧等。 */
        FALLING,
        /** 站着、踩着走就可能坏:回答者说它 {@link Touch#BREAKS_UNDERFOOT}(海龟蛋)。 */
        FRAGILE,
        /** 从半格以上落上去可能坏,平着走不坏:回答者说它 {@link Touch#BREAKS_ON_LANDING}(耕地、海龟蛋)。 */
        TRAMPLED
    }

    /**
     * 只由方块状态决定的那几种,按状态缓存成位掩码。流水与活板门梯子要看邻格,不在其中。危险、易碎、易踩坏三种是问来的
     * ({@link Touches}),回答者登记或撤回之后整张表作废重问。
     */
    private static final StateTable<Integer> STATE_KINDS = new StateTable<>(Semantics::stateKinds, Touches::revision);

    private Semantics() {}

    /** 这一格是不是某一种。 */
    public static boolean is(BlockGetter level, BlockPos pos, Kind kind) {
        return (mask(level, pos) & bit(kind)) != 0;
    }

    /** 这一格是 {@code kinds} 里的任何一种。 */
    public static boolean isAny(BlockGetter level, BlockPos pos, Set<Kind> kinds) {
        return (mask(level, pos) & mask(kinds)) != 0;
    }

    /**
     * 这一格的全部种类,一种一位(第 {@code kind.ordinal()} 位)。规划里一步要问几十格,按位与一个种类掩码({@link #mask(Set)})
     * 就答完,不建集合。
     */
    public static int mask(BlockGetter level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (state.isAir()) {
            return 0;
        }
        int bits = STATE_KINDS.of(state);
        if ((bits & WATERLOGGED) != 0) {
            // 身体被不被推走,以原版对这一格算出的水流为准:池边的源头也在流;气泡柱的水是源头,却竖着推人
            boolean flowing = state.is(Blocks.BUBBLE_COLUMN) || state.getFluidState().getFlow(level, pos).lengthSqr() > 0;
            bits |= bit(flowing ? Kind.FLOWING_WATER : Kind.WATER);
        }
        if ((bits & TRAPDOOR) != 0 && ladderTrapdoor(level, pos, state)) {
            bits |= bit(Kind.CLIMBABLE);
        }
        return bits & ~(WATERLOGGED | TRAPDOOR);
    }

    /**
     * 只由方块状态决定的那几种(流水与"开着的活板门接在梯子上"要看邻格,不在其中)。岩浆、危险、易碎、会塌这些种类都在里面,
     * 只问它们的地方不必读邻格。
     */
    public static int stateMask(BlockState state) {
        return state.isAir() ? 0 : STATE_KINDS.of(state) & ~(WATERLOGGED | TRAPDOOR);
    }

    /** 这个状态含着水(静水、流水、含水的方块):{@link #mask} 会给它水的种类,{@code Strides.inWater} 问的就是它。 */
    public static boolean wet(BlockState state) {
        return !state.isAir() && (STATE_KINDS.of(state) & WATERLOGGED) != 0;
    }

    /**
     * 这个状态可能是可攀爬的格:本身可攀爬,或是活板门(接没接在同向梯子上要看下面一格,{@link #mask} 才给得出)。
     * 答否的状态,{@link #mask} 一定不含 {@link Kind#CLIMBABLE}。
     */
    public static boolean mayClimb(BlockState state) {
        return !state.isAir() && (STATE_KINDS.of(state) & (bit(Kind.CLIMBABLE) | TRAPDOOR)) != 0;
    }

    /** 缓存位掩码里种类之外的两位,只用来省掉每次问的标签与类型检查:含着水(流不流要看这一格的水流),是活板门(接没接梯子要看下面一格)。 */
    private static final int WATERLOGGED = 1 << 30;
    private static final int TRAPDOOR = 1 << 29;

    private static int stateKinds(BlockState state) {
        Block block = state.getBlock();
        int bits = 0;
        if (state.getFluidState().is(FluidTags.WATER)) {
            bits |= WATERLOGGED;
        }
        if (block instanceof TrapDoorBlock) {
            bits |= TRAPDOOR;
        }
        if (state.getFluidState().is(FluidTags.LAVA)) {
            bits |= bit(Kind.LAVA);
        }
        if (state.is(BlockTags.CLIMBABLE)) {
            bits |= bit(Kind.CLIMBABLE);
        }
        if (openableByHand(state)) {
            bits |= bit(Kind.DOOR);
        }
        if (block instanceof FallingBlock) {
            bits |= bit(Kind.FALLING);
        }
        for (Touch touch : Touches.of(state)) {
            bits |= bit(kindOf(touch));
        }
        return bits;
    }

    /** 回答者说的事实对应寻路自己的格子种类,换算只在这一处。 */
    private static Kind kindOf(Touch touch) {
        return switch (touch) {
            case HURTS -> Kind.HAZARD;
            case BREAKS_UNDERFOOT -> Kind.FRAGILE;
            case BREAKS_ON_LANDING -> Kind.TRAMPLED;
        };
    }

    /** 问来的事实的版本:回答者登记或撤回之后它变,按状态记着的表凭它作废;从这些表推出来的表({@link CellFlags})也用它。 */
    static long revision() {
        return Touches.revision();
    }

    /** 一种一位的掩码,与 {@link #mask(BlockGetter, BlockPos)} 同一种编法。 */
    public static int bit(Kind kind) {
        return 1 << kind.ordinal();
    }

    /** 这些种类合成的掩码。 */
    public static int mask(Set<Kind> kinds) {
        int mask = 0;
        for (Kind kind : kinds) {
            mask |= bit(kind);
        }
        return mask;
    }

    /** 原版 {@code LivingEntity.trapdoorUsableAsLadder}:开着的活板门,正下方是朝向相同的梯子。 */
    private static boolean ladderTrapdoor(BlockGetter level, BlockPos pos, BlockState trapdoor) {
        if (!trapdoor.getValue(TrapDoorBlock.OPEN)) {
            return false;
        }
        BlockState below = level.getBlockState(pos.below());
        return below.is(Blocks.LADDER)
                && below.getValue(LadderBlock.FACING) == trapdoor.getValue(TrapDoorBlock.FACING);
    }

    // ==================== 门 ====================

    /**
     * 身体能不能用手开关它:木门与木活板门(原版按方块组的 {@code canOpenByHand})、所有栅栏门。铁门、铁活板门不能,
     * 它们开没开只看真实状态,几何照真实状态算。
     */
    public static boolean openableByHand(BlockState state) {
        Block block = state.getBlock();
        if (block instanceof DoorBlock door) {
            return door.type().canOpenByHand();
        }
        if (block instanceof TrapDoorBlock) {
            return trapdoorOpenableByHand(state);
        }
        return block instanceof FenceGateBlock;
    }

    /** 原版 {@code TrapDoorBlock} 的方块组是受保护的,按同一个判据:铁活板门之外的活板门都能用手开。 */
    private static boolean trapdoorOpenableByHand(BlockState state) {
        return !state.is(Blocks.IRON_TRAPDOOR);
    }

    /**
     * 身体开关一下之后的状态。门的上下两半由原版一起翻转,每一半都用这个求自己的新状态;几何按新状态从碰撞箱推导。
     *
     * @throws IllegalArgumentException 不是身体能用手开关的方块
     */
    public static BlockState toggled(BlockState state) {
        if (!openableByHand(state)) {
            throw new IllegalArgumentException("the body cannot operate " + state);
        }
        return state.cycle(BlockStateProperties.OPEN);
    }

    // ==================== 碰撞箱随世界或身体变化 ====================

    /**
     * 碰撞箱随世界或身体变化的方块:原版把它们标成 dynamic shape,不给缓存碰撞箱。原版里是这六种——
     * 脚手架(身体在它上面且没下蹲才托得住)、细雪(只托得住穿皮靴的实体与下落中的方块)、竹子与滴水石锥
     * (碰撞箱按坐标偏移)、潜影盒(开盖时变高)、移动中的活塞(形状在方块实体里)。模组方块碰撞箱带偏移的,原版要求
     * 同样标上。几何那几个类对这些不走缓存,按坐标与身体的脚高向原版现问。
     */
    public static boolean dynamicCollision(BlockState state) {
        return state.getBlock().hasDynamicShape();
    }

    // ==================== 起跳与步速 ====================

    /**
     * 脚在 {@code feetY} 时脚下方块的起跳系数,照原版 {@code Entity.getBlockJumpFactor}:先看脚所在那一格的方块,
     * 它不改起跳才看脚下半格处的方块。蜂蜜块是 0.5,其余原版方块是 1。
     */
    public static double jumpFactor(BlockGetter level, int x, double feetY, int z) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(x, Mth.floor(feetY), z);
        float here = level.getBlockState(pos).getBlock().getJumpFactor();
        if (here != 1.0F) {
            return here;
        }
        return level.getBlockState(pos.setY(Mth.floor(feetY - 0.500001))).getBlock().getJumpFactor();
    }

    /**
     * 脚在 {@code feetY} 时脚下方块的步速系数,照原版 {@code Entity.getBlockSpeedFactor}:脚所在那一格是水或气泡柱时就用它,
     * 否则它不改步速才看脚下半格处的方块。灵魂沙、蜂蜜块是 0.4,其余原版方块是 1。
     */
    public static double speedFactor(BlockGetter level, int x, double feetY, int z) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(x, Mth.floor(feetY), z);
        BlockState here = level.getBlockState(pos);
        float factor = here.getBlock().getSpeedFactor();
        if (here.is(Blocks.WATER) || here.is(Blocks.BUBBLE_COLUMN) || factor != 1.0F) {
            return factor;
        }
        return level.getBlockState(pos.setY(Mth.floor(feetY - 0.500001))).getBlock().getSpeedFactor();
    }

    // ==================== 流体里的身体 ====================

    /**
     * 脚底在 {@code (x, feetY, z)} 时是不是泡在水里,照原版 {@code EntityFluidInteraction#update}:脚所在那一格是水,水面不低于脚底加 0.001。
     * 原版据此在下一刻起按水里的物理走;身体上的 {@code isInWater()} 只在每一刻开头按上一刻末的位置更新,比这晚一刻,一刻能落一格多,
     * 按它认落点或判下一刻的物理会把落水的那一格越过去。凡是问"此刻这具身体在不在水里"的,问这一处。
     */
    public static boolean feetInWater(BlockGetter level, double x, double feetY, double z) {
        BlockPos pos = BlockPos.containing(x, feetY, z);
        FluidState fluid = level.getFluidState(pos);
        return fluid.is(FluidTags.WATER) && pos.getY() + fluid.getHeight(level, pos) >= feetY + 0.001;
    }

    // ==================== 眼睛 ====================

    /**
     * 眼睛在 {@code (x, eyeY, z)} 时是不是泡在水里,照原版 {@code Entity.updateFluidOnEyes}:眼睛所在那一格的水面高过眼睛。
     * 水下挖掘变慢看的就是它。
     */
    public static boolean eyeInWater(BlockGetter level, double x, double eyeY, double z) {
        BlockPos pos = BlockPos.containing(x, eyeY, z);
        FluidState fluid = level.getFluidState(pos);
        return fluid.is(FluidTags.WATER) && pos.getY() + fluid.getHeight(level, pos) > eyeY;
    }

    /**
     * 眼睛在 {@code (x, eyeY, z)} 时换不了气,照原版 {@code LivingEntity.baseTick}:眼睛泡在水里({@link #eyeInWater}),
     * 而眼睛所在那一格不是气泡柱——气泡柱里原版不扣氧气,照常回气。憋气按它算。
     */
    public static boolean breathless(BlockGetter level, double x, double eyeY, double z) {
        return eyeInWater(level, x, eyeY, z)
                && !level.getBlockState(BlockPos.containing(x, eyeY, z)).is(Blocks.BUBBLE_COLUMN);
    }
}
