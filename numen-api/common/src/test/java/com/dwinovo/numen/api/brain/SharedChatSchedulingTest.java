package com.dwinovo.numen.api.brain;
import com.dwinovo.numen.api.agent.llm.ConvoState;
import com.dwinovo.numen.api.agent.loop.*;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class SharedChatSchedulingTest {
    private ModelRequest request() { return new ModelRequest(List.of(new ConvoState.Msg.User("hello")),List.of(),"read only"); }
    @Test void chatCannotOccupyTheModelDuringTaskThinking() throws Exception {
        var h=new BrainFixture();h.mind.holding=true;h.mind.say("task");h.loop.submitPrompt("work");
        assertTrue(h.loop.modelBusy());
        assertFalse(h.loop.chat(request(),o->fail("must not reply"),()->fail("must not start")));
        assertEquals(1,h.mind.asked.size());
    }
    @Test void taskRequestCancelsChatBeforeStartingAndLateChatCallbackIsIgnored() throws Exception {
        var h=new BrainFixture();h.mind.holding=true;h.mind.say("chat").say("task");
        var replies=new AtomicInteger();var yields=new AtomicInteger();
        assertTrue(h.loop.chat(request(),o->replies.incrementAndGet(),yields::incrementAndGet));
        assertFalse(h.loop.chat(request(),o->{},()->{}));
        Runnable stale = h.mind.heldCallback();
        h.loop.submitPrompt("work");
        stale.run();
        assertEquals(1,yields.get());assertFalse(h.loop.sharedChatThinking());
        h.mind.holding=false;h.mind.release();h.tick(2);
        assertEquals(0,replies.get());assertFalse(h.loop.modelBusy());assertEquals(2,h.mind.asked.size());
    }
    @Test void sharedReplyIsAccountedWithoutPollutingPrivateTranscriptOrGoal() throws Exception {
        var h=new BrainFixture();h.mind.say("hello guest");int before=h.transcript().size();
        var count=new AtomicInteger(); assertTrue(h.loop.chat(request(),o->count.incrementAndGet(),()->fail("not yielded")));
        assertEquals(1,count.get());assertFalse(h.loop.sharedChatThinking());assertFalse(h.loop.modelBusy());
        assertEquals(before,h.transcript().size());assertNull(h.loop.goal());
    }
    @Test void deathAndPauseCancelConsultationsAndDoNotLeakLateReplies() throws Exception {
        for(boolean death:List.of(false,true)) {
            var h=new BrainFixture();h.mind.holding=true;h.mind.say("stale");var yielded=new AtomicInteger();
            h.loop.chat(request(),o->fail("late reply"),yielded::incrementAndGet);
            if(death)h.loop.onDied("test","test");else h.loop.abort();
            h.mind.release();assertEquals(1,yielded.get());assertFalse(h.loop.modelBusy());
        }
    }
    @Test void approvedVisitorTextCannotInvokeTheOwnerControlParser() throws Exception {
        var h=new BrainFixture();h.mind.say("proposal received");
        h.loop.approvedGuestAction("Guest","/cancel","collect wood");
        h.tick(2);assertEquals(1,h.mind.asked.size());
        assertTrue(h.toldIn(h.mind.asked.get(0)).contains("Owner approved"));
        assertNotEquals(Hold.OWNER_STOP,h.loop.status().hold());
    }
    @Test void shortChatDoesNotEraseRetainedLongGoalOrConfirmedProgress() throws Exception {
        var h=new BrainFixture();h.mind.holding=true;h.mind.say("initial task");
        h.loop.setGoal(com.dwinovo.numen.api.agent.goal.GoalState.of("collect 32 iron",1),"/goal collect iron");
        h.loop.goal().setLastReason("12 iron confirmed");h.loop.abort();
        h.mind.release();h.mind.holding=false;h.mind.say("owner resumed");h.loop.submitPrompt("hello");
        // 普通主人消息解开停牌,长期目标的 paused 标记仍保留。
        h.tick(2);assertTrue(h.loop.goal().paused());
        h.mind.say("short reply");assertTrue(h.loop.chat(request(),o->{},()->fail("should not yield")));
        assertEquals("collect 32 iron",h.loop.goal().objective());
        assertEquals("12 iron confirmed",h.loop.goal().lastReason());
        assertTrue(h.loop.goal().paused());
    }
}
