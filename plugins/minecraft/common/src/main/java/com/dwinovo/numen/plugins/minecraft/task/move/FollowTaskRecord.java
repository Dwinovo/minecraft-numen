package com.dwinovo.numen.plugins.minecraft.task.move;

import com.dwinovo.numen.api.task.Activity;
import com.dwinovo.numen.plugins.minecraft.nav.Walked;
import com.dwinovo.numen.api.sdk.ServerCall;
import com.dwinovo.numen.api.task.TaskRecord;

import java.util.UUID;

/**
 * 「跟着」——她当前在做的事就是跟着某个东西走一阵。默认是主人,给了 {@link #target} 就是跟着那一只。
 *
 * <p>总有一个时长:到点就以成功收场、发 task_finished(脚本等的就是它);期限比时长多留一截,到点收场的是任务自己,不是期限。
 *
 * <p>{@code keepWithin} 是跟到多近就算到位。到位之后任务<b>休眠</b>(而不是结束):
 * 身体让给别人,目标一走远它自己就醒过来。这跟原版 {@code Goal.canUse()} 是同一
 * 个道理——休眠不是失败。
 *
 * <p>跟着走和 {@code minecraft.move.walk} 是同一套走法:可挖可搭,不改地形走得到就不改,权限层说不许的格是墙。真跟不上时任务以失败收场,说清原因,
 * 回执里是这一路做到了哪。
 */
public final class FollowTaskRecord extends TaskRecord<Walked> {

    /** 跟到这么近就算到位(米)。 */
    public final double keepWithin;

    /**
     * 跟着谁,按 UUID 认。{@code null} = 主人。
     *
     * <p>UUID 跨重启不变:任务重启后重放,重放的那一行写的也是它,认到的还是同一只,认不到就是它没了。
     *
     * <p>这两种目标<b>消失的含义不一样</b>,所以任务里分两支:主人下线是暂时的,他会
     * 回来,那时该休眠等着;点名的实体死了或者被卸载就是没了,再等也不会回来,该收尾
     * 报给模型。
     */
    public final UUID target;

    /** 点名的那只叫什么,给人看的;跟主人时为 null。 */
    private final String targetName;

    /** 跟多久(游戏刻)。 */
    public final long forTicks;

    /** 期限比时长多留的那一截:到点收场的是任务自己。 */
    private static final long GRACE_TICKS = 5 * 20;

    public FollowTaskRecord(ServerCall source, double keepWithin, UUID target, String targetName, long forTicks) {
        super(source, source.her().level().getGameTime() + forTicks + GRACE_TICKS);
        if (forTicks <= 0) {
            throw new IllegalArgumentException("a follow always has a duration: " + forTicks);
        }
        this.keepWithin = keepWithin;
        this.target = target;
        this.targetName = targetName;
        this.forTicks = forTicks;
    }

    /** 跟的是谁,给人看的那个叫法。 */
    String who() {
        return target == null ? "you" : targetName;
    }

    /**
     * 一行人话 —— 这是<b>给模型看的</b>:{@code <current_task>} 与 task status 印的是它,主人看的是 {@link #activity()}。
     * 工具 id 不写进来,需要它的地方(运行时状态的 tool 属性、派发回执)本来就有。
     */
    @Override
    public String describe() {
        String who = target == null ? "you" : targetName;
        return "following " + who + " within " + (int) keepWithin + " m for " + forTicks / 20 + " s";
    }

    /** 给主人看的一句(头顶气泡、档案页),客户端按当前语言翻;{@link #describe()} 是给模型的。 */
    @Override
    public Activity activity() {
        return target == null
                ? Activity.of("numen_minecraft.activity.follow_owner", (int) keepWithin, forTicks / 20)
                : Activity.of("numen_minecraft.activity.follow", targetName, (int) keepWithin, forTicks / 20);
    }
}
