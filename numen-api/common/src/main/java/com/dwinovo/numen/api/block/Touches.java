package com.dwinovo.numen.api.block;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.Questions;

import net.minecraft.world.level.block.state.BlockState;

import java.util.EnumSet;
import java.util.Set;

/**
 * 问一圈"碰了会怎样":把登记着的回答者({@link BlockTouch})挨个问一遍,各人说的事实合成一份。Numen API 自己不认哪种方块伤身、
 * 会触发、一踩就坏,这一圈是唯一的出处;寻路问的就是这里。
 *
 * <p>没人回答就是普通方块。一个回答者抛了异常只丢它那一条、记进日志(点它的名字),别的回答照常。这里不记答案:回答只看状态,
 * 问的一方按状态记着最省,登记或撤回回答者之后凭 {@link #revision} 知道该重问。
 */
public final class Touches {

    private Touches() {}

    /** 任何线程:这个方块状态各回答者说的事实的并集;没人说是空集。 */
    public static Set<Touch> of(BlockState state) {
        EnumSet<Touch> said = EnumSet.noneOf(Touch.class);
        for (var answerer : Questions.BLOCK_TOUCH.answerers().entrySet()) {
            try {
                Set<Touch> touches = answerer.getValue().touches(state);
                if (touches != null) {
                    said.addAll(touches);
                }
            } catch (RuntimeException e) {
                Constants.LOG.error("[numen] answerer '{}' of question {} failed; what it knows is left out this time",
                        answerer.getKey(), Questions.BLOCK_TOUCH.id(), e);
            }
        }
        return said;
    }

    /** 这道题的登记表变过几次({@link com.dwinovo.numen.api.Question#revision}):记着答案的一方它变了就重问。 */
    public static long revision() {
        return Questions.BLOCK_TOUCH.revision();
    }
}
