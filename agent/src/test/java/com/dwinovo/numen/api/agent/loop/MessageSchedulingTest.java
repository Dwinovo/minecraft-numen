package com.dwinovo.numen.api.agent.loop;

import com.dwinovo.numen.api.agent.inbox.EventQueue;
import com.dwinovo.numen.api.agent.inbox.EventTypes;
import com.dwinovo.numen.api.agent.llm.ConvoState;
import com.dwinovo.numen.api.agent.provider.LlmToolCall;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class MessageSchedulingTest extends LoopHarness {
    private void send(String type, String text) {
        loop.push(List.of(new EventQueue.Entry(type, EventQueue.query(text, 0), T0, false)));
    }

    @Test void ordinaryMessagesBatchWithoutCancellingModelOrProgram() {
        send(EventTypes.QUEUED_QUERY, "挖铁");
        Call first = model.last();
        send(EventTypes.QUEUED_QUERY, "等会做箱子");
        assertFalse(first.cancel().isCancelled());
        assertEquals(1, model.calls.size());
        first.callTools(new LlmToolCall("dig", "lua", "{}"));
        send(EventTypes.QUEUED_QUERY, "箱子放家里");
        assertEquals(List.of("queued_query"), tools.arrivals);
        tools.finish("dig");
        assertTrue(model.last().lastUser().contains("等会做箱子"));
        assertTrue(model.last().lastUser().contains("箱子放家里"));
    }

    @Test void priorityCancelsOldModelButKeepsHistoryAndQueuedInput() {
        send(EventTypes.QUEUED_QUERY, "收集32铁，已经拿到12个");
        Call old = model.last();
        send(EventTypes.QUEUED_QUERY, "等会做箱子");
        send(EventTypes.PRIORITY_QUERY, "先过来");
        assertTrue(old.cancel().isCancelled());
        assertEquals(2, model.calls.size());
        assertEquals(List.of(false), tools.cancels, "只换推理,身体不是停止命令");
        assertTrue(model.last().lastUser().contains("先过来"));
        assertTrue(model.last().lastUser().contains("等会做箱子"));
        assertTrue(transcript.snapshot().stream().anyMatch(m -> m instanceof ConvoState.Msg.User u
                && u.content().contains("已经拿到12个")));
        old.callTools(new LlmToolCall("stale", "lua", "{}"));
        old.stream("旧回复");
        assertTrue(tools.batch.isEmpty(), "迟到请求不能再触发动作");
        assertTrue(eventsOf(LoopEvent.ModelDelta.class).isEmpty());
    }

    @Test void twoSilentToolTurnsYieldAnAnswerWithoutDiscardingTheTaskChain() {
        send(EventTypes.QUEUED_QUERY, "收集32铁");
        model.last().callTools(new LlmToolCall("one", "lua", "{}"));
        tools.finish("one");
        model.last().callTools(new LlmToolCall("two", "lua", "{}"));
        tools.finish("two");
        assertTrue(model.last().request().systemPrompt().contains("<reply_checkpoint>"));
        model.last().say("拿到一些铁了，我继续找。");
        assertEquals(4, model.calls.size(), "汇报后仍能继续,不丢长期行动链");
        assertFalse(model.last().request().systemPrompt().contains("<reply_checkpoint>"));
        model.last().callTools(new LlmToolCall("three", "lua", "{}"));
        assertEquals("three", tools.batch.get(0).id());
    }

    @Test void unsupportedCheckpointToolsNeverRun() {
        send(EventTypes.QUEUED_QUERY, "挖矿");
        model.last().callTools(new LlmToolCall("one", "lua", "{}")); tools.finish("one");
        model.last().callTools(new LlmToolCall("two", "lua", "{}")); tools.finish("two");
        model.last().callTools(new LlmToolCall("forbidden", "lua", "{}"));
        assertTrue(tools.batch.isEmpty());
        assertEquals(Hold.FAILED, loop.hold());
        assertEquals(Cause.INVALID_REPLY, eventsOf(LoopEvent.TurnFailed.class).get(0).cause().code());
        assertEquals(3, model.calls.size(), "端点无视约束时不无限重试");
    }

    @Test void whitespaceOnlyCheckpointDoesNotStartAnEndlessReplyLoop() {
        send(EventTypes.QUEUED_QUERY, "挖矿");
        model.last().callTools(new LlmToolCall("one", "lua", "{}")); tools.finish("one");
        model.last().callTools(new LlmToolCall("two", "lua", "{}")); tools.finish("two");
        model.last().say(" \n\t ");
        assertEquals(Hold.FAILED, loop.hold());
        assertEquals(Cause.EMPTY_REPLY, eventsOf(LoopEvent.TurnFailed.class).get(0).cause().code());
        assertEquals(3, model.calls.size(), "空白不是有效汇报,不能因此无限续开纯文字请求");
        assertTrue(tools.batch.isEmpty());
    }

    @Test void pauseCancelsInFlightImmediatelyAndPreservesQueuedMessages() {
        send(EventTypes.QUEUED_QUERY, "挖矿");
        Call old = model.last();
        send(EventTypes.QUEUED_QUERY, "待会做箱子");
        loop.halt(HaltReason.OWNER_PAUSE);
        assertTrue(old.cancel().isCancelled());
        assertEquals(List.of(true), tools.cancels);
        assertEquals(1, inbox.count(EventTypes.QUEUED_QUERY));
        assertEquals(Hold.OWNER_STOP, loop.hold());
    }
}
