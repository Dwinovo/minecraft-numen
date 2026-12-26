package com.dwinovo.numen.api.agent.loop;

import com.dwinovo.numen.api.agent.llm.ThinkingBudget;
import com.dwinovo.numen.api.agent.llm.ToolOutcome;
import com.dwinovo.numen.api.agent.provider.LlmToolCall;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ThinkingBudgetTest extends LoopHarness {
    @Test
    void continuedWorkUsesLowerBudgetButFailureReplansOnceIncludingRetry() {
        ownerSays("mine");
        assertEquals(ThinkingBudget.NORMAL, model.last().request().budget());
        model.last().callTools(new LlmToolCall("c1", "Lua", "{}"));
        tools.finish("c1");
        assertEquals(ThinkingBudget.CONTINUE, model.last().request().budget());
        model.last().callTools(new LlmToolCall("c2", "Lua", "{}"));
        tools.finish(tools.sink, "c2", ToolOutcome.failure("blocked"));
        assertEquals(ThinkingBudget.REPLAN, model.last().request().budget());
        model.last().fail(Cause.of(Cause.NETWORK));
        assertEquals(ThinkingBudget.REPLAN, model.last().request().budget());
        model.last().callTools(new LlmToolCall("c3", "Lua", "{}"));
        tools.finish("c3");
        assertEquals(ThinkingBudget.CONTINUE, model.last().request().budget());
    }

    @Test
    void finishedTaskPromptsReplanning() {
        worldEvent("task done", true);
        assertEquals(ThinkingBudget.REPLAN, model.last().request().budget());
    }
}
