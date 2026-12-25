package com.dwinovo.numen.plugins.minecraft.task.base;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.TaskRecord;
import com.dwinovo.numen.api.task.TaskState;

/**
 * 伸手够得着才做的一下:{@code minecraft.use_block}、{@code minecraft.use_entity}、{@code minecraft.hit} 共用的形状。够得着就动手
 * ({@link #act});够不着当场失败,说离多远、下一步怎么走过去,身体一步不挪。走过去是另一个函数的事({@code minecraft.walk}):
 * 去不去、走多远、为它挖不挖路是她的决定,由她的程序写在前面。
 *
 * @param <R> the concrete {@link TaskRecord} subtype for this task.
 * @param <V> the value it hands the script on success (what {@code R} declares).
 */
public abstract class InReachTask<R extends TaskRecord<V>, V> extends AbstractCompanionTask<R, V> {

    protected InReachTask(NumenPlayer player, R record) {
        super(player, record);
    }

    /** 这一刻动手之前要不要够得着什么:指名了一格或一只实体、还没按完是;没指名、已经按下去了、目标没了是否。 */
    protected abstract boolean needsReach();

    /** 指名的那一格、那只实体够不着时的失败({@link Precondition#outOfReach});够得着是 null。 */
    protected abstract Precondition.Failure outOfReach();

    /** Do the bounded thing at the target; return {@link TaskState#RUNNING} or a terminal state. */
    protected abstract TaskState act();

    /** 每刻动手之前都问一次够不够得着:等主人答复的那段时间里,目标和她都可能挪开。 */
    @Override
    protected final TaskState onTick() {
        if (needsReach()) {
            // 身体还没站稳(刚落地、跳在半空)时判不了够不够得着:等它站稳,不拿半空里的一刻下"够不着"的结论
            if (!bodySettled()) {
                return TaskState.RUNNING;
            }
            Precondition.Failure far = outOfReach();
            if (far != null) {
                fail(far.message(), far.type(), far.hint());
                return TaskState.FAILED;
            }
        }
        return act();
    }

    @Override
    protected abstract String successMessage();
}
