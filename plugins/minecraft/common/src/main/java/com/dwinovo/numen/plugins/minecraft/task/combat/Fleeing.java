package com.dwinovo.numen.plugins.minecraft.task.combat;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.Task;
import com.dwinovo.numen.api.task.TaskResult;
import com.dwinovo.numen.api.task.TaskState;
import com.dwinovo.numen.plugins.minecraft.Constants;
import com.dwinovo.numen.plugins.minecraft.combat.Danger;
import com.dwinovo.numen.plugins.minecraft.combat.Haven;
import com.dwinovo.numen.plugins.minecraft.combat.Menace;
import com.dwinovo.numen.plugins.minecraft.nav.Trip;
import com.dwinovo.numen.plugins.minecraft.pathing.search.Goals;
import com.dwinovo.numen.plugins.minecraft.pathing.spec.RouteSpec;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 躲避:往 {@link Menace#FLEE_DISTANCE} 格外跑,跑到追她的东西都离开那么远就收场({@link TaskState#SUCCESS})。什么时候开始跑不归这里:
 * 那是身体应对敌对生物的一场应对按主人的设置定的({@code MobDefenseChain});怎么打归 {@link AttackCompanionTask},这里不挥刀。
 *
 * <h2>跑不掉</h2>
 * 挑不出落点、或往落点的寻路走不通,连续 {@link #MAX_RETREAT_FAILURES} 次就是退不掉:站着挨打是确定的死,背水一战至少有机会。
 * 这时以 {@link TaskState#FAILED} 收场,由应对改成就地还手。
 *
 * <h2>落点一次挑定,跑到才换</h2>
 * 方向的连续性就是不绕圈的全部原因。路径每 {@link #REPLAN_TICKS} 刻重算一次,这一刻的怪折进边成本,路线拐开而
 * 目标不变。
 */
public final class Fleeing implements Task {

    /**
     * 跑的时候扫多远。必须<b>大于</b> {@link Menace#FLEE_DISTANCE},否则她一边跑一边有新的怪进入视野,落点每几刻
     * 换一次,等于没有落点。
     */
    private static final double SCAN_RADIUS = 40.0;

    /** 离落点这么近就算到了,该重新挑下一个。 */
    private static final double HAVEN_ARRIVED = 2.0;

    /**
     * 跑的路上多久重算一次路线(刻)。二十刻是怪走四五格的量级;再密就是把路径反复拆了重建,疾跑的加速起不来。
     */
    private static final int REPLAN_TICKS = 20;

    /** 往落点的寻路连续失败几次算"退不掉"。 */
    private static final int MAX_RETREAT_FAILURES = 3;

    private Trip nav;
    private BlockPos haven;
    private long plannedAt;
    private int retreatFailures;
    /** 这一刻在追她、她正从它们那里跑的实体 id:{@link #dealingWith} 答的就是这一份。 */
    private Set<Integer> chasers = Set.of();

    @Override
    public TaskState tick(NumenPlayer companion) {
        List<Mob> chasing = Danger.after(companion, Menace.FLEE_DISTANCE);
        if (chasing.isEmpty()) {
            return TaskState.SUCCESS;   // 追她的都在三十二格外了
        }
        chasers = new HashSet<>();
        chasing.forEach(mob -> chasers.add(mob.getId()));
        if (haven == null || companion.blockPosition().closerThan(haven, HAVEN_ARRIVED)) {
            haven = Haven.awayFrom(companion, Menace.hostilesAround(companion, SCAN_RADIUS));
            stopNav();
        }
        if (haven == null) {
            // 四下都没有能站的落点:和往落点的路走不通一样,算一次退不掉
            return ++retreatFailures >= MAX_RETREAT_FAILURES ? cornered(companion) : TaskState.RUNNING;
        }
        long now = companion.level().getGameTime();
        if (nav != null && now - plannedAt >= REPLAN_TICKS) {
            stopNav();   // 到点重算:落点不变,只让这一刻的怪进边成本
        }
        if (nav == null) {
            plannedAt = now;
            // 路上要绕开谁:四十格内每一只,经过它们身边的格变贵;落点旁边站着一只怪也算到了,不然她永远到不了、
            // 也就永远不换落点
            nav = Trip.to(companion, Goals.within(Goals.at(haven), 0, HAVEN_ARRIVED), RouteSpec.defaults(), haven)
                    .avoiding(() -> Menace.dangers(companion, SCAN_RADIUS));
        }
        Trip.Status status = nav.tick();
        if (status == Trip.Status.FAILED) {
            stopNav();
            haven = null;   // 这个方向走不通,下一刻换一个
            if (++retreatFailures >= MAX_RETREAT_FAILURES) {
                return cornered(companion);
            }
        } else {
            if (status == Trip.Status.ARRIVED) {
                stopNav();
                haven = null;
            }
            retreatFailures = 0;
        }
        return TaskState.RUNNING;
    }

    /** 退不掉。 */
    private TaskState cornered(NumenPlayer companion) {
        stopNav();
        companion.controls().releaseAll();
        Constants.LOG.info("[numen-flee] cannot get away, fighting back on the spot");
        return TaskState.FAILED;
    }

    @Override
    public boolean dealingWith(NumenPlayer companion, Entity attacker) {
        return attacker != null && chasers.contains(attacker.getId());
    }

    private void stopNav() {
        if (nav != null) {
            nav.stop();
            nav = null;
        }
    }

    @Override
    public void stop(NumenPlayer companion, StopReason why) {
        // 被更急的反射抢走(摔落、换气):落点留着,回来接着跑;收场与身体没了都由持有者撤掉整个对象
        stopNav();
    }

    /** 收场(跑开了、退不掉、整场应对被撤掉):把导航放下。它不是模型派的活,没有回执。 */
    @Override
    public TaskResult result(TaskState terminal) {
        stopNav();
        return null;
    }

    @Override
    public String name() {
        return "flee";
    }
}
