package com.dwinovo.numen.api.agent.loop;

import com.dwinovo.numen.api.agent.inbox.EventQueue;
import com.dwinovo.numen.api.agent.inbox.EventTypes;
import com.dwinovo.numen.api.agent.llm.ToolOutcome;
import com.dwinovo.numen.api.agent.provider.LlmToolCall;
import com.dwinovo.numen.script.ScriptCall;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 一轮里的调用按顺序执行:一个做完才派下一个。其中的程序整段在服务端跑,这里只管顺序:程序在跑的时候后面的调用等着;来了急件叫服务端
 * 让程序停在调用之间,程序被叫停回来,余下的调用逐条回"没执行";切断叫服务端当场停下它。
 *
 * <p>假的执行口把派出去的调用停在 {@link #pending} 里等测试替它回结果。
 */
class SerialCallsTest {

    private final Map<String, Consumer<SerialCalls.Settled>> pending = new LinkedHashMap<>();
    private final List<String> dispatched = new ArrayList<>();
    private final List<String> told = new ArrayList<>();
    private final Map<String, String> results = new LinkedHashMap<>();
    private final List<String> reported = new ArrayList<>();
    private int settles;

    private final SerialCalls.Port port = new SerialCalls.Port() {
        @Override
        public void invoke(LlmToolCall call, Consumer<SerialCalls.Settled> done) {
            dispatched.add(call.id());
            pending.put(call.id(), done);
        }

        @Override
        public boolean preemptible(LlmToolCall call) {
            return "Lua".equals(call.name());
        }

        @Override
        public void preempt(LlmToolCall call, String why) {
            told.add("preempt " + call.id() + ": " + why);
            pending.remove(call.id()).accept(new SerialCalls.Settled("{\"success\":true,\"message\":\"moved on\"}", null,
                    List.of(), why));
        }

        @Override
        public void abandon(LlmToolCall call) {
            told.add("abandon " + call.id());
        }
    };

    private final SerialCalls calls = new SerialCalls(port);

    private final ToolPort.Sink sink = new ToolPort.Sink() {
        @Override
        public void started(LlmToolCall call) {
        }

        @Override
        public void finished(LlmToolCall call, String resultJson) {
            assertNull(results.put(call.id(), resultJson), call.id() + " 拿到了两个结果");
        }

        @Override
        public void settled() {
            settles++;
        }

        @Override
        public void called(LlmToolCall program, ScriptCall.Called called) {
            reported.add(program.id() + " " + called.function() + (called.kind() == null ? "" : " " + called.kind()));
        }
    };

    private static LlmToolCall tool(String id) {
        return new LlmToolCall(id, "Skill", "{}");
    }

    private static LlmToolCall program(String id) {
        return new LlmToolCall(id, "Lua", "{\"code\":\"x\"}");
    }

    private void answer(String id, String result) {
        pending.remove(id).accept(SerialCalls.Settled.of(result));
    }

    private static EventQueue.Entry ownerWords(String words) {
        return new EventQueue.Entry(EventTypes.QUERY, EventQueue.query(words, 0L, "player@000001 (Owner)"), 0, false);
    }

    @Test
    void theNextCallGoesOutOnlyWhenTheLastOneHasItsResult() {
        calls.run(List.of(tool("a"), tool("b")), sink);
        assertEquals(List.of("a"), dispatched);

        answer("a", "{\"success\":true}");
        assertEquals(List.of("a", "b"), dispatched);
        assertEquals(0, settles);

        answer("b", "{\"success\":true}");
        assertEquals(1, settles);
        assertEquals(List.of("a", "b"), List.copyOf(results.keySet()));
    }

    @Test
    void inputWhileAToolIsStillRunningDropsNothingAndTellsNoOne() {
        calls.run(List.of(tool("a"), tool("b")), sink);
        calls.arrived(ownerWords("先停一下"), true);
        assertEquals(List.of("a"), dispatched);
        assertTrue(results.isEmpty(), "工具本身有界短:等它的结果,输入跟下一次调用走");
        assertTrue(told.isEmpty(), "工具本身不可抢先");

        answer("a", "{\"success\":true}");
        assertEquals(List.of("a", "b"), dispatched);
    }

    @Test
    void anUrgentInputPreemptsTheCallInFlightAndTheRestOfTheBatchIsNotRun() {
        calls.run(List.of(program("p"), tool("after"), tool("later")), sink);
        assertEquals(List.of("p"), dispatched, "程序在跑着,后面的等着");

        calls.arrived(new EventQueue.Entry(EventTypes.OWNER_HURT, "<event>危险</event>", 0, true), true);
        assertEquals(List.of("preempt p: an urgent owner_hurt event arrived"), told);
        assertFalse(ToolOutcome.failed(results.get("p")), "被抢先的调用当场以端口给的结果结算");
        for (String skipped : List.of("after", "later")) {
            assertTrue(ToolOutcome.failed(results.get(skipped)), results.get(skipped));
            assertTrue(results.get(skipped).contains("Not run") && results.get(skipped)
                    .contains("an urgent owner_hurt event arrived"), "原因取被抢先的那一句: " + results.get(skipped));
        }
        assertEquals(List.of("p"), dispatched);
        assertEquals(1, settles);

        calls.arrived(ownerWords("等等"), true);
        assertEquals(1, told.size(), "没有在飞的调用了,不再抢先");
    }

    @Test
    void theOwnerSpeakingNamesTheOwnerAsTheReason() {
        calls.run(List.of(program("p"), tool("after")), sink);
        calls.arrived(ownerWords("等等"), true);
        assertEquals(List.of("preempt p: your owner spoke"), told);
        assertTrue(results.get("after").contains("your owner spoke"), results.get("after"));
    }

    @Test
    void aNonUrgentInputDoesNotPreemptTheProgram() {
        calls.run(List.of(program("p")), sink);
        calls.arrived(new EventQueue.Entry(EventTypes.REFLEX, "<event>x</event>", 0, false), false);
        assertTrue(told.isEmpty());
    }

    @Test
    void aProgramThatEndedOnItsOwnLetsTheBatchGoOn() {
        calls.run(List.of(program("p"), tool("after")), sink);
        pending.remove("p").accept(SerialCalls.Settled.of("{\"success\":true}"));
        assertEquals(List.of("p", "after"), dispatched);
    }

    @Test
    void cuttingOffAbandonsTheCallInFlightAndTheRestOfTheBatch() {
        calls.run(List.of(program("p"), tool("b")), sink);
        Consumer<SerialCalls.Settled> late = pending.get("p");

        assertEquals(List.of("p", "b"), calls.cancel());
        assertEquals(List.of("abandon p"), told);
        late.accept(SerialCalls.Settled.of("{\"success\":true}"));
        assertTrue(results.isEmpty(), "放弃之后回来的结果无处可报");
        assertFalse(calls.holds("p"));
        assertEquals(0, settles);
    }

    @Test
    void cancellingTellsThePortOnlyAboutTheCallInFlight() {
        calls.run(List.of(tool("a"), tool("b")), sink);
        assertEquals(List.of("a", "b"), calls.cancel());
        assertEquals(List.of("abandon a"), told);
    }

    @Test
    void aBatchHandedOverWhileSettlingIsRunToo() {
        SerialCalls atOnce = new SerialCalls(new SerialCalls.Port() {
            @Override
            public void invoke(LlmToolCall call, Consumer<SerialCalls.Settled> done) {
                done.accept(SerialCalls.Settled.of("{\"success\":true}"));
            }

            @Override
            public boolean preemptible(LlmToolCall call) {
                return false;
            }

            @Override
            public void preempt(LlmToolCall call, String why) {
            }

            @Override
            public void abandon(LlmToolCall call) {
            }
        });
        List<LlmToolCall> second = List.of(tool("second"));
        atOnce.run(List.of(tool("first")), new ToolPort.Sink() {
            @Override
            public void started(LlmToolCall call) {
            }

            @Override
            public void finished(LlmToolCall call, String resultJson) {
                results.put(call.id(), resultJson);
            }

            @Override
            public void settled() {
                settles++;
                if (settles == 1) {
                    atOnce.run(second, sink);   // 模型当场又回了一批
                }
            }
        });
        assertTrue(results.containsKey("second"), "结算时当场收下的下一批照样执行");
        assertEquals(2, settles);
    }

    @Test
    void synchronousResultsDoNotRecurse() {
        SerialCalls atOnce = new SerialCalls(new SerialCalls.Port() {
            @Override
            public void invoke(LlmToolCall call, Consumer<SerialCalls.Settled> done) {
                done.accept(SerialCalls.Settled.of("{\"success\":true}"));
            }

            @Override
            public boolean preemptible(LlmToolCall call) {
                return false;
            }

            @Override
            public void preempt(LlmToolCall call, String why) {
            }

            @Override
            public void abandon(LlmToolCall call) {
            }
        });
        List<LlmToolCall> many = new ArrayList<>();
        for (int i = 0; i < 20_000; i++) {
            many.add(tool("c" + i));
        }
        atOnce.run(many, sink);
        assertEquals(20_000, results.size());
        assertEquals(1, settles);
    }
}
