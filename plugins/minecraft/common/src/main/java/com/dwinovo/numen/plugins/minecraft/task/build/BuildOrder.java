package com.dwinovo.numen.plugins.minecraft.task.build;

import net.minecraft.core.BlockPos;

import java.util.Comparator;
import java.util.function.Predicate;

/**
 * 施工顺序与节奏的<b>唯一定义</b>:先后(比较器)、站多近与快慢({@link Pace},以及时长估计与时限)。全是无状态纯函数——派发方
 * ({@link #deadlineTicks})与施工任务共用同一份,不许各拍各的。
 */
public final class BuildOrder {

    private BuildOrder() {}

    /**
     * 要走过去时走到离那一格水平几格以内:比 {@link Pace#reach} 近,站定一次能放一片;走到刚够得着就停的话,放一两块又得挪一步。
     */
    public static final int APPROACH = 3;

    /**
     * 施工的快慢:每 {@code everyTicks} 刻落至多 {@code cells} 格,离要放的那一格水平不超过 {@code reach} 格才放。只量水平:高处的格
     * 站在它底下附近就放,不为够到它搭脚手架。
     */
    public record Pace(int cells, int everyTicks, int reach) {

        /** 花料的(生存):每秒十格、站在五格以内,看得清她在一块一块地放。 */
        public static final Pace SURVIVAL = new Pace(1, 2, 5);
        /** 不花料的(创造):图的是快,每刻三十格;放得快就得够得远,不然工夫都花在来回走上。 */
        public static final Pace CREATIVE = new Pace(30, 1, 16);

        /** 这一份施工图用哪个速度。 */
        public static Pace of(boolean consumeMaterials) {
            return consumeMaterials ? SURVIVAL : CREATIVE;
        }
    }

    /**
     * 施工顺序:低层先(下面盖好了上面才有依托),同一层里离 {@code feet}(她的脚所在的那一格)近的先,只量水平——与 {@link Pace#reach}
     * 同一把尺子,所以她走到够得着某一格的地方之后,排在最前的那一格一定也够得着。她身体占着的格({@code occupied})放在这一层的
     * 最后:得先从里面走出来才放得了,别的都放完了再为它挪一步。末两项只为顺序完全确定。
     */
    public static Comparator<BuildTaskRecord.Target> from(BlockPos feet, Predicate<BlockPos> occupied) {
        return Comparator
                .comparingInt((BuildTaskRecord.Target t) -> t.pos().getY())
                .thenComparing(t -> occupied.test(t.pos()))
                .thenComparingInt(t -> {
                    int dx = t.pos().getX() - feet.getX();
                    int dz = t.pos().getZ() - feet.getZ();
                    return dx * dx + dz * dz;
                })
                .thenComparingInt(t -> t.pos().getZ())
                .thenComparingInt(t -> t.pos().getX());
    }

    /** 按 {@code pace} 放 {@code cellCount} 格要多少刻——派发方据此定时限。走路不算在内:走着的刻不耗时限。 */
    public static long estimatedTicks(int cellCount, Pace pace) {
        return (long) Math.ceil(Math.max(1, cellCount) / (double) pace.cells()) * pace.everyTicks();
    }

    private static final long MIN_DEADLINE_TICKS = 60 * 20;
    /** 施工预计时长之上再留的余量。 */
    private static final double DEADLINE_SLACK = 1.6;

    /** 施工时限:施工预计时长再留一截余量。预计时长就是 {@link #estimatedTicks}。 */
    public static long deadlineTicks(int cellCount, Pace pace) {
        return Math.max(MIN_DEADLINE_TICKS, (long) (estimatedTicks(cellCount, pace) * DEADLINE_SLACK));
    }
}
