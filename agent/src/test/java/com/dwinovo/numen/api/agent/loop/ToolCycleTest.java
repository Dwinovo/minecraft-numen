package com.dwinovo.numen.api.agent.loop;

import com.dwinovo.numen.api.agent.llm.ToolOutcome;
import com.dwinovo.numen.api.agent.provider.LlmToolCall;
import org.junit.jupiter.api.Test;

import static com.dwinovo.numen.api.agent.loop.ToolCycle.Signal.*;
import static org.junit.jupiter.api.Assertions.*;

class ToolCycleTest extends LoopHarness {
    private final ToolCycle history = new ToolCycle();
    private int seq;
    private void finish(String name, String text, boolean failed, boolean docs) {
        history.result(new LlmToolCall("call"+seq++,name,"{}"),text,failed,docs);
    }
    @Test void failedActionFollowedByReadingTheSameDocsWarnsOnceAndStops() {
        for (int i=1; i<=3; i++) {
            finish("help","signature",false,true);
            assertEquals(NONE,history.settled());
            finish("craft","no iron",true,false);
            assertEquals(i==3 ? STOP : i==2 ? WARN : NONE,history.settled());
        }
    }

    @Test void repeatOnAnotherCallIdIsStillARepeatButContentChangesMatter() {
        finish("docs","a",false,true); assertEquals(NONE,history.settled());
        finish("docs","a",false,true); assertEquals(WARN,history.settled());
        finish("docs","b",false,true); assertEquals(NONE,history.settled());
        finish("docs","b",false,true); assertEquals(WARN,history.settled());
        history.reset();
        finish("docs","b",false,true); assertEquals(NONE,history.settled());
    }

    @Test void realProgressInSameBatchBreaksTheCycle() {
        for (int i=0;i<12;i++) {
            finish("docs","recipe",false,true);
            finish("craft","made one",false,false);
            finish("store","full",true,false);
            assertEquals(NONE,history.settled());
        }
    }

    @Test void newInstructionDuringThirdAttemptIsNotSwallowedByTheGuard() {
        ownerSays("mine");
        for (int i=0;i<3;i++) {
            model.last().callTools(tool("id"+i));
            if (i==2) ownerSays("Use the pickaxe I just gave you");
            tools.finish(tools.sink,"id"+i,ToolOutcome.failure("no pickaxe"));
        }
        assertEquals(4,model.calls.size());
        assertTrue(model.last().lastUser().contains("just gave you"));
        assertTrue(eventsOf(LoopEvent.TurnFailed.class).isEmpty());
    }

    @Test void identicalSuccessfulJobsAreNeverStopped() {
        ownerSays("make 9 parts");
        for (int i=0;i<9;i++) {
            model.last().callTools(tool("id"+i));
            tools.finish(tools.sink,"id"+i,ToolOutcome.success("made one"));
        }
        assertEquals(10,model.calls.size());
        assertTrue(eventsOf(LoopEvent.TurnFailed.class).isEmpty());
    }

    @Test
    void twoFailuresWarnAndThreeIdenticalFailuresStop() {
        ownerSays("mine");
        for (int i = 1; i <= 3; i++) {
            model.last().callTools(tool("id" + i));
            tools.finish(tools.sink, "id" + i, ToolOutcome.failure("no pickaxe"));
            if (i == 2) assertTrue(model.last().lastUser().contains("repeated twice"));
        }
        assertEquals(3, model.calls.size());
        assertNull(loop.phase());
        assertEquals(Cause.TOOL_CYCLE, eventsOf(LoopEvent.TurnFailed.class).get(0).cause().code());
        ownerSays("I have supplied a pickaxe");
        assertEquals(4, model.calls.size());
    }
}
