package com.dwinovo.numen.api.entity;

import com.dwinovo.numen.api.task.Activity;
import com.dwinovo.numen.api.task.BodyHold;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 独占身体的本能的变化检测:相同不推、变了推——每 tick 都检查一次,判错了要么界面画的是旧的,要么每 tick 推一个包。
 */
class CompanionStateWatchTest {

    @Test
    void aHoldIsPushedWhenItBeginsChangesOrEndsAndNeverWhileItStaysTheSame() {
        CompanionStateWatch watch = new CompanionStateWatch();
        BodyHold fighting = new BodyHold("mob_defense", "fighting", Activity.of("k.fighting"), 100);

        assertFalse(watch.holdChangedSince(null), "没有本能独占身体,不因为它推包");
        assertTrue(watch.holdChangedSince(fighting), "开始独占就推");
        assertFalse(watch.holdChangedSince(new BodyHold("mob_defense", "fighting", Activity.of("k.fighting"), 100)),
                "同一次独占的内容没变,每刻问都不推");
        assertTrue(watch.holdChangedSince(new BodyHold("mob_defense", "running", Activity.of("k.fleeing"), 100)),
                "改成躲避要推");
        assertTrue(watch.holdChangedSince(null), "放手了也要推:客户端手里那份得清掉");
        assertFalse(watch.holdChangedSince(null));
    }
}
