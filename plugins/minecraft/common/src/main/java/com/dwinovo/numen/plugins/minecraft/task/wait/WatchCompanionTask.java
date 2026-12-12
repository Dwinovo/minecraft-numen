package com.dwinovo.numen.plugins.minecraft.task.wait;

import com.dwinovo.numen.api.Questions;
import com.dwinovo.numen.api.describe.Descriptions;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.sdk.EntityLabel;
import com.dwinovo.numen.api.sdk.LuaCodecs;
import com.dwinovo.numen.api.sdk.Seen;
import com.dwinovo.numen.api.task.TaskState;
import com.dwinovo.numen.plugins.minecraft.FailureType;
import com.dwinovo.numen.plugins.minecraft.task.base.AbstractCompanionTask;
import com.dwinovo.numen.plugins.minecraft.tools.perception.ScanApi;

import java.util.List;
import java.util.Map;

/**
 * {@code time watch} 的身体活:站着不动,每刻把"这是什么"那个问题对着这一只实体问一遍({@link Descriptions}),回答里有了点名的那几个值
 * 就收工,看够了时长也收工;两种都交回它在那一刻完整的样子(和 {@code minecraft.scan.entity} 说的是同一份),等没等到由调用的人自己读。
 * 它认的只是"回答里有这几个值",不认哪一种实体、哪一个字段:浮漂咬钩、狼坐下、模组的回答者说的事,都是同一条路。
 *
 * <p>等的是"现在是不是这样",不是"变了没有":开始时已经是这样就当刻收工,所以两次调用之间发生的事不会漏掉,中途来回变的字段
 * (浮漂刚落水时在水面上下弹)也不用调用的人一次次接着盯。
 *
 * <p>按刻看是这件活留在 Java 里的原因:要等的窗口可以短到一两秒,而程序每次调用要一刻,还有每段程序的调用次数上限,
 * 一下一下地问着等不起。
 */
public final class WatchCompanionTask extends AbstractCompanionTask<WatchTaskRecord, Seen> {

    private long startedAt;
    /** 收工那一刻它完整的样子:等到了的那一刻,或时限到的那一刻。 */
    private Seen seen;
    private boolean met;

    public WatchCompanionTask(NumenPlayer player, WatchTaskRecord record) {
        super(player, record);
    }

    @Override
    protected void onStart() {
        startedAt = player.level().getGameTime();
        player.controls().stop();
    }

    @Override
    protected TaskState onTick() {
        if (gone()) {
            fail(EntityLabel.of(r.target) + " is gone after " + watched() + "s of watching", FailureType.TARGET_LOST);
            return TaskState.FAILED;
        }
        met = holds(r.wanted, LuaCodecs.encode(Descriptions.of(Questions.ENTITY, player, r.target)));
        if (met || player.level().getGameTime() >= r.until) {
            seen = ScanApi.full(player, r.target);
            succeed();
            return TaskState.SUCCESS;
        }
        return TaskState.RUNNING;
    }

    /**
     * actual 里有没有 wanted 点名的每一个值。两边都是脚本的普通值:表按键一层层往下比,没点名的键不比;列表要一样长、逐项如此;
     * 数按大小比(脚本里的 1 与 1.0 是同一个数);其余要相等。
     */
    static boolean holds(Object wanted, Object actual) {
        if (wanted instanceof Map<?, ?> table) {
            return actual instanceof Map<?, ?> has
                    && table.entrySet().stream().allMatch(e -> holds(e.getValue(), has.get(e.getKey())));
        } else if (wanted instanceof List<?> list) {
            return actual instanceof List<?> has && has.size() == list.size()
                    && java.util.stream.IntStream.range(0, list.size()).allMatch(i -> holds(list.get(i), has.get(i)));
        } else if (wanted instanceof Number number) {
            return actual instanceof Number has && has.doubleValue() == number.doubleValue();
        } else {
            return wanted.equals(actual);
        }
    }

    private boolean gone() {
        return r.target.isRemoved() || !r.target.isAlive() || r.target.level() != player.level();
    }

    /** 真看了几秒。 */
    private double watched() {
        return Math.round((player.level().getGameTime() - startedAt) / 2.0) / 10.0;
    }

    /** 收工时是那一刻记下的样子;中途被叫停,是它此刻的样子(不在了就没有)。 */
    @Override
    protected Seen value() {
        if (seen != null) {
            return seen;
        }
        return gone() ? null : ScanApi.full(player, r.target);
    }

    /** No nav / overlay to release. */
    @Override
    protected void cleanup() {}

    @Override
    protected String successMessage() {
        return "watched " + EntityLabel.of(r.target) + " " + watched() + "s: "
                + (met ? "it is as you named" : "time is up, it is not as you named");
    }

    @Override
    protected String cancelledMessage() {
        return "stopped watching " + EntityLabel.of(r.target) + " after " + watched() + "s of " + r.seconds + "s";
    }
}
