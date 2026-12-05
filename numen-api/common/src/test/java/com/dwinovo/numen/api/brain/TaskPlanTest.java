package com.dwinovo.numen.api.brain;

import com.dwinovo.numen.api.agent.llm.ConvoState;
import com.dwinovo.numen.api.agent.llm.ToolOutcome;
import com.dwinovo.numen.api.agent.loop.LoopEvent;
import com.dwinovo.numen.api.agent.provider.AssistantTurn;
import com.dwinovo.numen.api.agent.provider.LlmToolCall;
import com.dwinovo.numen.api.agent.tool.TodoTool;
import com.dwinovo.numen.api.store.Io;
import com.dwinovo.numen.api.store.JsonDoc;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TaskPlanTest {
    @TempDir Path home;
    private TaskPlan open() {
        return new TaskPlan(new JsonDoc(home.resolve("task_plan.json"), JsonDoc.Format.of(1),
                Io.direct(e -> { throw new AssertionError(e); })));
    }
    private LlmToolCall plan() {
        return new LlmToolCall("p1", "todo", "{\"items\":[\"[x] Gather wood\",\"[>] Build shelter\",\"[ ] Return home\"]}");
    }
    @Test void completedToolResultsSurviveCompactionAndRestart() {
        var p = open();
        p.on(new LoopEvent.ToolFinished(1, plan(), ToolOutcome.success("plan written")));
        p.on(new LoopEvent.TranscriptBoundary(LoopEvent.Boundary.COMPACT));
        assertEquals(3, open().items().size());
        assertEquals(TodoTool.Status.IN_PROGRESS, open().items().get(1).status());
        assertEquals("Return home", open().json().get(2).getAsJsonObject().get("content").getAsString());
        assertTrue(open().runtimeXml().contains("Build shelter"));
        assertTrue(open().runtimeXml().contains("pause state"));
    }
    @Test void aFailedPlanDoesNotReplaceThePreviouslyAcceptedOne() {
        var p = open();
        p.on(new LoopEvent.ToolFinished(1, plan(), ToolOutcome.success("plan written")));
        p.on(new LoopEvent.ToolFinished(2, new LlmToolCall("bad", "todo", "{}"), ToolOutcome.failure("invalid")));
        assertEquals(3, p.items().size());
    }
    @Test void clearAlsoClearsTheSavedPlanAndDoesNotResurrectOldHistory() {
        var p = open();
        p.on(new LoopEvent.ToolFinished(1, plan(), ToolOutcome.success("plan written")));
        p.on(new LoopEvent.TranscriptBoundary(LoopEvent.Boundary.CLEAR));
        var reopened = open();
        reopened.restore(List.of(new ConvoState.Msg.Assistant(new AssistantTurn("", List.of(plan()), null)),
                new ConvoState.Msg.Tool("p1", ToolOutcome.success("old plan"))));
        assertTrue(reopened.items().isEmpty());
    }
    @Test void migrationOnlyAcceptsAnActuallyFinishedSuccessfulPlan() {
        var p = open();
        p.restore(List.of(new ConvoState.Msg.Assistant(new AssistantTurn("", List.of(plan()), null))));
        assertTrue(p.items().isEmpty());
        var next = open();
        next.restore(List.of(new ConvoState.Msg.Assistant(new AssistantTurn("", List.of(plan()), null)),
                new ConvoState.Msg.Tool("p1", ToolOutcome.success("plan written"))));
        assertEquals(3, next.items().size());
    }
}
