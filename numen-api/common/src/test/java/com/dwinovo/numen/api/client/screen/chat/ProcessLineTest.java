package com.dwinovo.numen.api.client.screen.chat;

import com.dwinovo.numen.api.agent.provider.LlmToolCall;
import com.dwinovo.numen.api.agent.tool.ScriptTool;
import com.dwinovo.numen.api.client.screen.chat.ProcessLine.Step;
import com.dwinovo.numen.api.client.screen.chat.ProcessLine.Wait;
import com.dwinovo.numen.script.ScriptEngine;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProcessLineTest {

    private static LlmToolCall lua(String id, String code) {
        return new LlmToolCall(id, ScriptEngine.IN_USE.toolName(), ScriptTool.args(code, "do it").toString());
    }

    private static Step done(String id, long start, long end) {
        return Step.call(lua(id, "return 1"), start, end, false, false, "ok");
    }

    @Test
    void aThoughtLastsFromThePreviousRecordToItsTurn() {
        assertEquals(3000, Step.thought("hm", 10_000, 13_000).millis(99_000, List.of()));
    }

    @Test
    void aCallLastsFromItsTurnToItsResult() {
        assertEquals(2000, done("a", 13_000, 15_000).millis(99_000, List.of()));
    }

    @Test
    void aRunningStepLastsUntilNow() {
        Step running = Step.call(lua("a", "x"), 13_000, 0, true, false, null);
        assertEquals(4500, running.millis(17_500, List.of()));
        assertEquals(1200, Step.liveThought("hm", 16_300).millis(17_500, List.of()));
    }

    @Test
    void recordsWithoutATimeAndCallsThatNeverGotAResultCountZero() {
        assertEquals(0, Step.thought("hm", 0, 0).millis(99_000, List.of()));
        assertEquals(0, Step.call(lua("a", "x"), 13_000, 0, false, true, null).millis(99_000, List.of()));
    }

    @Test
    void totalRunsFromWhereTheProcessBeganToTheLastEnd() {
        List<Step> steps = List.of(Step.thought("a", 10_000, 13_000), done("c1", 13_000, 15_000),
                Step.thought("b", 15_000, 17_000));
        assertEquals(7000, ProcessLine.totalMillis(10_000, steps, 99_000, List.of()));
        assertEquals(9000, ProcessLine.totalMillis(8_000, steps, 99_000, List.of()), "等模型回第一句的那两秒也算她的");
    }

    @Test
    void totalOfARunningProcessRunsToNow() {
        List<Step> steps = List.of(Step.thought("a", 10_000, 13_000),
                Step.call(lua("c1", "x"), 13_000, 0, true, false, null));
        assertEquals(9000, ProcessLine.totalMillis(10_000, steps, 19_000, List.of()));
    }

    @Test
    void totalWithoutAFirstTimeIsZero() {
        assertEquals(0, ProcessLine.totalMillis(0, List.of(done("c1", 0, 0)), 19_000, List.of()));
    }

    @Test
    void theTimeTheOwnerTakesToAnswerIsNotHers() {
        Step thought = Step.thought("a", 10_000, 13_000);
        Step asked = done("ask", 13_000, 73_000);
        List<Wait> waits = List.of(Wait.during(asked));
        assertEquals(0, asked.millis(99_000, waits));
        assertEquals(3000, ProcessLine.totalMillis(10_000, List.of(thought, asked), 99_000, waits));
    }

    @Test
    void aWaitStillOpenHoldsTheClockUntilTheOwnerAnswers() {
        Step running = Step.call(lua("c", "x"), 13_000, 0, true, false, null);
        List<Wait> open = List.of(new Wait(15_000, 0));
        assertEquals(2000, running.millis(40_000, open));
        assertEquals(5000, ProcessLine.totalMillis(10_000, List.of(running), 40_000, open));
        assertEquals(22_000, running.millis(40_000, List.of(new Wait(15_000, 20_000))), "answered: the clock runs again");
    }

    @Test
    void waitsThatOverlapAreTakenOffOnceAndOnesOutsideNotAtAll() {
        Step call = done("c", 10_000, 30_000);
        assertEquals(10_000, call.millis(99_000,
                List.of(new Wait(15_000, 22_000), new Wait(12_000, 20_000), new Wait(5_000, 8_000), new Wait(40_000, 0))));
    }

    @Test
    void aCallForTheOwnerThatNeverGotAnAnswerTakesNothingOffItsNeighbours() {
        Step dead = Step.call(lua("a", "x"), 13_000, 0, false, true, null);
        assertEquals(3000, done("b", 13_000, 16_000).millis(99_000, List.of(Wait.during(dead))));
    }

    @Test
    void secondsFloor() {
        assertEquals(2, ProcessLine.seconds(2999));
        assertEquals(0, ProcessLine.seconds(999));
    }

    /** 等模型是过程里活着的一步:它是眼下那一步,整段的时间跟着它走到此刻;它没有内容,也不算调用。 */
    @Test
    void waitingForTheModelKeepsTheProcessAliveAndItsClockRunning() {
        Step waiting = Step.awaiting(15_000);
        List<Step> afterACall = List.of(done("c1", 13_000, 15_000), waiting);
        assertSame(waiting, ProcessLine.current(afterACall));
        assertEquals(7000, ProcessLine.totalMillis(12_000, afterACall, 19_000, List.of()));
        assertEquals(4000, ProcessLine.totalMillis(15_000, List.of(waiting), 19_000, List.of()), "还没有第一步:从她开始等的那一刻算");
        assertTrue(waiting.awaiting());
        assertFalse(done("c1", 1, 2).awaiting());
        assertFalse(Step.liveThought("hm", 1).awaiting());
        assertEquals(1, ProcessLine.calls(afterACall).size());
        assertFalse(ProcessLine.lastFailed(afterACall));
    }

    @Test
    void hasCallsTellsWorkedFromThought() {
        assertTrue(ProcessLine.hasCalls(List.of(Step.thought("a", 1, 2), done("c1", 2, 3))));
        assertFalse(ProcessLine.hasCalls(List.of(Step.thought("a", 1, 2))));
    }

    @Test
    void failureCountsOnlyWhenTheLastStepFailed() {
        Step bad = Step.call(lua("c1", "x"), 1, 2, false, true, "{\"success\":false}");
        assertTrue(ProcessLine.lastFailed(List.of(done("c0", 0, 1), bad)));
        assertFalse(ProcessLine.lastFailed(List.of(bad, done("c2", 2, 3))));
        assertFalse(ProcessLine.lastFailed(List.of(bad, Step.thought("then", 2, 3))));
    }

    @Test
    void theCurrentStepIsTheLiveThoughtElseTheFirstRunningCall() {
        Step live = Step.liveThought("hm", 5);
        Step running = Step.call(lua("c2", "x"), 3, 0, true, false, null);
        assertSame(live, ProcessLine.current(List.of(done("c1", 1, 3), running, live)));
        assertSame(running, ProcessLine.current(List.of(done("c1", 1, 3), running)));
        assertNull(ProcessLine.current(List.of(done("c1", 1, 3))));
    }

    @Test
    void firstLineSkipsBlankLeadersAndKeepsTheRestOut() {
        assertEquals("first", ProcessLine.firstLine("\n  \n first \nsecond"));
        assertEquals("", ProcessLine.firstLine("  \n"));
    }
}
