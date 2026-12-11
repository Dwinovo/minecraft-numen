package com.dwinovo.numen.api.task.chain;

import com.dwinovo.numen.api.entity.Look;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.Task;
import com.dwinovo.numen.api.task.TaskState;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * 看一眼——空闲姿态(第 4 层,和 {@link SpeakingLookChain} 同一层):她要了一份场景(body 0015),身体没有别的事可做时,不指定看哪里就
 * 朝左转、再朝右转、转回原来的朝向与俯仰;指定了一个点就朝它转过去,停一会儿,转回来。用颈部模型({@link Look#steer})一刻一刻转,不瞬间甩过去。
 *
 * <p>只有场景请求被答复那一刻能开始它({@code CompanionTickDispatcher#glance}),模型没有入口。转回了原位,身体的状态没变,所以不报给模型。
 *
 * <p>让位:调度器每刻问第 4 层谁能做,这一件排在 {@link SpeakingLookChain} 之前——它是被明确要的一个短动作,说话时看着主人是一直开着的,
 * 看完了接着看主人。这一刻没拿到身体(反射、同步动作、当前任务在占着),或做到一半被它们顶掉了,就丢掉不做、不去恢复朝向:头已经归那件事了
 * ({@link #cancel},由大脑在每刻选完之后调)。
 */
public final class GlancePose implements Task {

    /** 朝左、朝右各转多少度:够明显地看到身侧,又不到扭头向后。 */
    private static final float SIDE_DEGREES = 60.0F;
    /** 看向一点后停多久(刻):半秒,像人看一眼那样,不是盯着。 */
    private static final int DWELL_TICKS = 10;
    /** 到位的容差(度):颈部模型最后一步直接落在目标上,差的只是浮点。 */
    private static final float ARRIVED = 0.01F;

    /** 一站:转到哪个朝向,到了之后停几刻。 */
    private record Stop(float yaw, float pitch, int dwell) {}

    /** 要走的几站;没有在看是 null。 */
    private List<Stop> stops;
    private int next;
    /** 当前这一站到了之后已经停了几刻;还没到是 -1。 */
    private int held;

    /**
     * 开始看一眼,从身体此刻的朝向出发、最后回到它。已经在看着时不重来:再开一次会把半路的朝向当成"原来的朝向"。
     *
     * @param at 看哪个点;不指定是 {@code null}(看她自己四周)
     */
    public void begin(NumenPlayer companion, Vec3 at) {
        if (stops != null) {
            return;
        }
        float yaw = companion.getYRot();
        float pitch = companion.getXRot();
        if (at == null) {
            stops = List.of(new Stop(yaw - SIDE_DEGREES, pitch, 0), new Stop(yaw + SIDE_DEGREES, pitch, 0),
                    new Stop(yaw, pitch, 0));
        } else {
            Vec3 eye = companion.getEyePosition();
            stops = List.of(new Stop(Look.yawOf(at.x - eye.x, at.z - eye.z), Look.pitchOf(at.x - eye.x, at.y - eye.y, at.z - eye.z),
                    DWELL_TICKS), new Stop(yaw, pitch, 0));
        }
        next = 0;
        held = -1;
    }

    /** 不看了:没轮到,或被顶掉。 */
    public void cancel() {
        stops = null;
    }

    @Override
    public boolean canRun(NumenPlayer companion) {
        return stops != null;
    }

    @Override
    public TaskState tick(NumenPlayer companion) {
        Stop stop = stops.get(next);
        companion.look().steer(stop.yaw(), stop.pitch());
        if (held >= 0) {
            held++;
        } else if (Math.abs(Mth.wrapDegrees(companion.getYRot() - stop.yaw())) < ARRIVED
                && Math.abs(companion.getXRot() - stop.pitch()) < ARRIVED) {
            held = 0;
        }
        if (held >= stop.dwell()) {
            next++;
            held = -1;
            if (next == stops.size()) {
                stops = null;
                return TaskState.SUCCESS;
            }
        }
        return TaskState.RUNNING;
    }

    @Override
    public void stop(NumenPlayer companion, StopReason why) {}

    @Override
    public String name() {
        return "glance";
    }
}
