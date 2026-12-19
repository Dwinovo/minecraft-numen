package com.dwinovo.numen.api.agent.loop;

import com.dwinovo.numen.api.agent.inbox.EventQueue;
import com.dwinovo.numen.api.agent.inbox.EventTypes;
import com.dwinovo.numen.api.agent.llm.ToolOutcome;
import com.dwinovo.numen.api.agent.provider.LlmToolCall;
import com.dwinovo.numen.script.ScriptCall;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.function.Consumer;

/**
 * 模型一次回复里的调用按顺序执行:一个做完了才派下一个。工具口({@link ToolPort})的实现把"怎么执行一个调用"交给 {@link Port},
 * 顺序与等待都在这里;这里不认识程序,也不认识任何一种工具。
 *
 * <h2>等的时候来了急件、被切断</h2>
 * 一个调用在飞时来了一条要立刻叫醒她的输入(主人说话、急事,急不急是收件箱的规则算的):在飞的调用若能被抢先
 * ({@link Port#preemptible}),就抢先它({@link Port#preempt}):端口当场以一个结局了结它、写明为什么;这一批余下还没派的调用
 * 各回一条"没执行",随即调模型回应来的那件事。抢先意味着什么(程序转到后台接着跑、等主人作答的提问摘下面板)是工具的事。
 * 切断({@link #cancel}):在飞的与排着的调用全部作废、返回它们的 id。
 * 不能被抢先的调用在跑时不看输入:它们有界短,结算之后输入跟下一次调用走(队列的插话档)。
 *
 * <p>纯 JVM。一切状态只在内核的线程上读写;{@link Port} 的结果回调要切回这个线程再交进来。
 */
public final class SerialCalls {

    /**
     * 一个调用的结局。{@code ending} 是程序怎么结束的(结构化的,给评测读);不是程序的调用是 null。{@code stoppedFor} 是调用被抢先
     * 了结的原因(给这一批余下的调用写"没执行");不是被抢先的是 null。
     */
    public record Settled(String result, ScriptCall.Ending ending, List<ScriptCall.Called> calls, String stoppedFor) {

        /** 一个工具的结果:没有程序里的调用,不是被抢先的。 */
        public static Settled of(String result) {
            return new Settled(result, null, List.of(), null);
        }
    }

    /** 执行调用要的几样东西。 */
    public interface Port {

        /** 执行一个调用。结局经 {@code done} 恰好交回一次,当场或之后都行;交回之后再来的不算。 */
        void invoke(LlmToolCall call, Consumer<Settled> done);

        /** 这个调用在飞时,急件到了能不能抢先它。 */
        boolean preemptible(LlmToolCall call);

        /**
         * 抢先这个在飞的调用({@link #preemptible}):端口当场以一个 {@link Settled} 了结它(经 {@link #invoke} 的回报口,
         * {@code stoppedFor} 填 {@code why}),结果里写明被什么抢先、它手上的事怎样了。
         *
         * @param why 给模型的原因:"your owner spoke"、"an urgent <type> event arrived"
         */
        void preempt(LlmToolCall call, String why);

        /** 这一轮被切断,这个在飞的调用作废:它登记的收尾在这里跑(等主人作答的提问摘下面板)。切断之后它的结局不再要。 */
        void abandon(LlmToolCall call);
    }

    private final Port port;

    /** 这一批还没派出去的调用。 */
    private final Deque<LlmToolCall> queue = new ArrayDeque<>();
    /** 派出去、结果还没回来的那一个;没有是 null。 */
    private LlmToolCall inFlight;
    /** 这一批的回报口;结算之后摘掉,之后再来的结果无处可报。 */
    private ToolPort.Sink sink;
    /** 正在 {@link #advance} 的那一圈里:当场回来的结果不递归,由这一圈接着往下走。 */
    private boolean advancing;

    public SerialCalls(Port port) {
        this.port = port;
    }

    /** 收下一批调用,按顺序执行;每个派出、结算时经 {@code sink} 各报一次,全部结算后报一次 settled。 */
    public void run(List<LlmToolCall> calls, ToolPort.Sink sink) {
        this.sink = sink;
        queue.addAll(calls);
        advance();
    }

    /**
     * 一条输入到了,{@code urgent} 是它要不要立刻叫醒她(队列的急件规则算出来的)。有一个能被抢先的调用在飞:是急件就抢先它,
     * 它当场结算(由 {@link #finish} 接着往下走)。
     */
    public void arrived(EventQueue.Entry entry, boolean urgent) {
        if (urgent && inFlight != null && port.preemptible(inFlight)) {
            port.preempt(inFlight, what(entry));
        }
    }

    /** 来的是什么:主人开口,或某种急事。 */
    private static String what(EventQueue.Entry entry) {
        return EventTypes.get(entry.type()).ownerWords()
                ? "your owner spoke"
                : "an urgent " + entry.type() + " event arrived";
    }

    /**
     * 放弃这一批里还没结果的调用(在飞的与排着的),返回它们的 id;等着的那件身体任务不归这里管。
     */
    public List<String> cancel() {
        List<String> ids = new ArrayList<>();
        if (inFlight != null) {
            port.abandon(inFlight);
            ids.add(inFlight.id());
        }
        for (LlmToolCall call : queue) {
            ids.add(call.id());
        }
        inFlight = null;
        queue.clear();
        sink = null;
        advancing = false;
        return ids;
    }

    /** 这个调用的结果还会不会来:在飞,或者还排着。 */
    public boolean holds(String callId) {
        if (inFlight != null && inFlight.id().equals(callId)) {
            return true;
        }
        return queue.stream().anyMatch(call -> call.id().equals(callId));
    }

    /** 结果还会来的调用的 id:在飞的和还排着的。 */
    public List<String> outstanding() {
        List<String> ids = new ArrayList<>();
        if (inFlight != null) {
            ids.add(inFlight.id());
        }
        queue.forEach(call -> ids.add(call.id()));
        return ids;
    }

    /** 在飞的那一个;没有是 null。 */
    public LlmToolCall inFlight() {
        return inFlight;
    }

    /** 手上这一个:在飞的,没有就是下一个要派的;都没有是 null。 */
    public LlmToolCall current() {
        return inFlight != null ? inFlight : queue.peek();
    }

    /** 往下走:没有在飞的就派下一个;这一批派完了就报 settled。当场回来的结果、settled 里当场收下的下一批都由这一圈接着走,不递归。 */
    private void advance() {
        if (advancing) {
            return;
        }
        advancing = true;
        try {
            while (inFlight == null && sink != null) {
                LlmToolCall call = queue.poll();
                if (call == null) {
                    ToolPort.Sink done = sink;
                    sink = null;
                    done.settled();
                    continue;
                }
                sink.started(call);
                inFlight = call;
                port.invoke(call, settled -> finish(call, settled));
            }
        } finally {
            advancing = false;
        }
    }

    private void finish(LlmToolCall call, Settled settled) {
        if (inFlight != call) {
            return;   // 已经被放弃,或者重复、迟到的结果
        }
        inFlight = null;
        if (settled.ending() != null) {
            sink.ended(call, settled.ending(), settled.calls());
        }
        sink.finished(call, settled.result());
        for (ScriptCall.Called called : settled.calls()) {
            sink.called(call, called);
        }
        if (settled.stoppedFor() != null) {
            dropRest(settled.stoppedFor());
        }
        advance();
    }

    /** 余下还没派的调用各回一条"没执行"。 */
    private void dropRest(String stoppedFor) {
        List<LlmToolCall> dropped = new ArrayList<>(queue);
        queue.clear();
        String why = ToolOutcome.failure("Not run: the call before it was stopped (" + stoppedFor
                + "); read what came in, then decide what to do next.");
        for (LlmToolCall call : dropped) {
            sink.finished(call, why);
        }
    }
}
