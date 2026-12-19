package com.dwinovo.numen.api.agent.tool;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.agent.inbox.EventQueue;
import com.dwinovo.numen.api.agent.llm.ToolOutcome;
import com.dwinovo.numen.api.agent.loop.SerialCalls;
import com.dwinovo.numen.api.agent.loop.ToolPort;
import com.dwinovo.numen.api.agent.provider.LlmToolCall;
import com.dwinovo.numen.api.CompanionEvent;
import com.dwinovo.numen.api.agent.loop.Program;
import com.dwinovo.numen.api.program.ProgramHost;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * 一只同伴的工具口:循环内核把模型一次回复里的调用交给它,它逐个执行、把结果报回。她的大脑({@code CompanionLoop})用这一份。
 *
 * <p>顺序与等待——一次一个、等的时候来了急件抢先它——是 {@link SerialCalls} 的。这里只管一个调用怎么执行:跑 Lua 的那个工具
 * ({@link ScriptTool})的调用是一整段程序,整段交给 {@link ProgramHost},它在身体与数据旁边跑完;别的工具(装技能、记计划、记札记、
 * 接进来的 MCP 工具)按名字取出来,在这里就地执行,结果之后从任何线程经 {@link ToolCall#complete} 回来。
 *
 * <h2>程序的回执交给谁</h2>
 * 这里记着自己派出、结局还没回来的每一段程序,和它的回执交给谁({@link Route}):等它的那次调用(前台),或没人等、作为一条事件
 * 交给她({@link LateEnd},晚到)。程序放在后台({@code run_in_background})、等的时候被急件抢先、这一轮被切断,都是前台变晚到,
 * 此后它的结局只走晚到这一路。这是等待的账,不是身体在干什么的第二份记录。
 *
 * <p>线程:都在大脑的线程上;{@link ProgramHost} 的回报口要切回来再交进来。
 */
public final class CompanionToolPort implements ToolPort, SerialCalls.Port {

    /** 一段没有调用在等回执的程序结束了:程序编号、她写的那一句、结局。收件的人把它作为一条事件({@code NumenEvents.programEnded})放进她的收件箱。 */
    @FunctionalInterface
    public interface LateEnd {
        void ended(String programId, String description, Program.Outcome outcome);
    }

    /** 一段程序的回执交给谁。 */
    private enum Route {
        /** 派它的那次调用在等。 */
        FOREGROUND,
        /** 没人等:作为一条事件交给她。 */
        LATE
    }

    /** 一段派出去、结局还没回来的程序。 */
    private static final class Launched {
        /** 派它的那次工具调用的编号:哪次调用在等它;程序自己的编号是登记它的那个键。 */
        final String callId;
        final String description;
        Route route = Route.FOREGROUND;

        Launched(String callId, String description) {
            this.callId = callId;
            this.description = description;
        }
    }

    private final UUID companion;
    /** 每个调用派出那一刻取一次:客户端上它带着此刻看得见的那具身体(出了视距是 null)。 */
    private final Supplier<? extends ToolAnchor> anchor;
    private final ProgramHost programs;
    private final ToolBook tools;
    private final LateEnd lateEnd;
    private final SerialCalls calls;

    /** 派出去、结局还没回来的程序,按程序的编号,先派的在前。 */
    private final Map<String, Launched> launched = new LinkedHashMap<>();
    /** 在飞的那一个的回报口;没有在飞的是 null。 */
    private java.util.function.Consumer<SerialCalls.Settled> inFlightDone;
    /** 在飞的那一个若是个工具(不是程序)就是它的调用:被放弃时它登记的收尾在这里跑。 */
    private ToolCall inFlightTool;

    /**
     * @param programs 程序交给谁跑:座位把程序送到服务端,由服务端的 {@code LocalPrograms} 跑
     * @param tools    她看得到的工具:模型点名的工具从这里取
     * @param lateEnd  没人等的回执交给谁
     */
    public CompanionToolPort(UUID companion, Supplier<? extends ToolAnchor> anchor, ProgramHost programs,
                             ToolBook tools, LateEnd lateEnd) {
        this.companion = companion;
        this.anchor = anchor;
        this.programs = programs;
        this.tools = tools;
        this.lateEnd = lateEnd;
        this.calls = new SerialCalls(this);
    }

    /** 收下这一批调用,按顺序执行。 */
    @Override
    public void run(List<LlmToolCall> batch, Sink sink) {
        calls.run(batch, sink);
    }

    @Override
    public void arrived(EventQueue.Entry entry, boolean urgent) {
        calls.arrived(entry, urgent);
    }

    /**
     * 收掉这批所有未决调用(在飞 + 排着),返回它们的 id;同时切断自己派出、结局还没回来的每一段程序(在等的,和放在后台的):
     * 它们当场停下,回执走晚到那一路。只清自己派的,外接模型挂在同一只同伴身上的调用不动。
     *
     * @param stopBody 要不要连身体一起叫停:主人按停止要,他要她立刻住手;死亡、登出、外接接管、遣散、收场不要
     */
    @Override
    public List<String> cancel(boolean stopBody) {
        List<String> ids = calls.cancel();
        inFlightDone = null;
        abandonTool();
        for (String id : new ArrayList<>(launched.keySet())) {
            launched.get(id).route = Route.LATE;
            programs.cutOff(companion, id, stopBody);
        }
        if (stopBody) {
            programs.stopBody(companion);
        }
        return ids;
    }

    /** 到服务端的连接断了:自己派出、结局还没回来的程序,回执从此由服务端存着,这里的账作废,不发事件。等着的那次调用以失败收场。 */
    public void connectionLost() {
        programs.lost();
        List<String> ids = new ArrayList<>(launched.keySet());
        for (String id : ids) {
            Launched program = launched.remove(id);
            if (program.route == Route.FOREGROUND && inFlightDone != null) {
                inFlightDone.accept(SerialCalls.Settled.of(ToolOutcome.failure("the connection to the server was lost; "
                        + "program " + id + " was left to the server")));
            }
        }
    }

    /** 自己派出、结局还没回来的程序有几段(在等的和放在后台的)。 */
    public int programsRunning() {
        return launched.size();
    }

    /** 这个调用的结果还会不会来:在飞,或者还排着。 */
    public boolean holds(String callId) {
        return calls.holds(callId);
    }

    /** 结果还会来的调用的 id(在飞的与排着的):历史里没结果、又不在这里的调用是被切断的。 */
    public List<String> outstanding() {
        return calls.outstanding();
    }

    /** 派出去、结果还没回来的那一个;没有是 null。 */
    public LlmToolCall inFlight() {
        return calls.inFlight();
    }

    /** 手上这一件的工具名(在飞的,没有就是下一个要派的),空闲返回 null。 */
    public String currentToolName() {
        LlmToolCall call = calls.current();
        return call == null ? null : call.name();
    }

    /** 手上这一件在主人面板上读作什么({@link NumenTool#summary});空闲或没有可说的是空串。 */
    public String currentSummary() {
        LlmToolCall call = calls.current();
        return call == null ? "" : NumenTool.summaryOf(tools.resolve(call.name()), call.arguments());
    }

    /** 在飞的是个工具:它登记的收尾跑一遍(等主人作答的提问就此摘下面板)。 */
    private void abandonTool() {
        ToolCall tool = inFlightTool;
        inFlightTool = null;
        if (tool != null) {
            tool.abandon();
        }
    }

    // ---- SerialCalls.Port ----

    /** 在飞的是自己派出的一段程序,或一个等主人作答的工具。 */
    @Override
    public boolean preemptible(LlmToolCall call) {
        NumenTool tool = tools.resolve(call.name());
        return launchedBy(call.id()) != null || tool != null && tool.waitsForOwner();
    }

    /**
     * 程序转到后台接着跑(服务端什么也不知道,程序照跑),这次调用以一句话结算;等主人作答的工具当场了结,她读到的是被什么打断了。
     */
    @Override
    public void preempt(LlmToolCall call, String why) {
        Map.Entry<String, Launched> program = launchedBy(call.id());
        if (program != null) {
            program.getValue().route = Route.LATE;
            inFlightDone.accept(new SerialCalls.Settled(ToolOutcome.success(why + "; program " + program.getKey()
                    + " moved to the background and keeps running; its receipt arrives as a program_ended event."),
                    null, List.of(), why));
            return;
        }
        abandonTool();
        String result = ToolOutcome.failure("Stopped before your owner answered (" + why
                + "); read what came in, then decide what to do next.");
        inFlightDone.accept(new SerialCalls.Settled(result, null, List.of(), why));
    }

    /** 等主人作答的工具的收尾(摘下面板);程序的账由 {@link #cancel} 统一收。 */
    @Override
    public void abandon(LlmToolCall call) {
        abandonTool();
    }

    /**
     * 执行一个调用:程序整段交给 {@link ProgramHost};别的按名字取工具,交给它一个绑着这只同伴的 {@link ToolCall}。没有这个工具、参数写错、
     * 工具抛出,都当场回一条失败。
     */
    @Override
    public void invoke(LlmToolCall call, java.util.function.Consumer<SerialCalls.Settled> done) {
        NumenTool tool = tools.resolve(call.name());
        if (tool == null) {
            Constants.LOG.warn("[numen-dispatch#{}] LLM called unknown tool '{}' (id={})",
                    companion, call.name(), call.id());
            done.accept(SerialCalls.Settled.of(ToolOutcome.failure("unknown tool: " + call.name())));
            return;
        }
        java.util.function.Consumer<SerialCalls.Settled> landed = landing(call, done);
        // 日志是公开的(服主、mclo.gs):工具参数(程序源码)只记多大,不记原文
        Constants.LOG.info("[numen-dispatch#{}] dispatch tool={} id={} args={} chars",
                companion, call.name(), call.id(), call.arguments().length());
        try {
            if (tool instanceof ScriptTool) {
                launch(call, ScriptTool.parse(call.arguments()), landed);
                return;
            }
            // 带规范名(tool.name())而不是 LLM 写的那个:大小写宽松只在 resolve 这一步
            ToolCall toolCall = new ToolCall(call.id(), tool.name(), call.arguments(), anchor.get(),
                    json -> landed.accept(SerialCalls.Settled.of(json)));
            inFlightTool = toolCall;
            tool.invoke(toolCall);
        } catch (IllegalArgumentException invalid) {
            landed.accept(SerialCalls.Settled.of(ToolOutcome.failure("invalid arguments: " + invalid.getMessage())));
        } catch (RuntimeException ex) {
            Constants.LOG.warn("[numen-dispatch#{}] tool {} threw (id={}): {}",
                    companion, call.name(), call.id(), ex.getMessage());
            landed.accept(SerialCalls.Settled.of(ToolOutcome.failure(ex.getMessage())));
        }
    }

    /**
     * 程序交给宿主。放在后台的({@code run_in_background}):服务端受理了这次调用就以一句话结算,回执此后走晚到;没受理,回执就是这次
     * 调用的结果。不放后台的:回执是这次调用的结果,除非等的时候被抢先或切断,那样走晚到。
     */
    private void launch(LlmToolCall call, ScriptTool.Program program, java.util.function.Consumer<SerialCalls.Settled> landed) {
        String programId;
        do {
            programId = Program.newId();
        } while (launched.containsKey(programId));
        String id = programId;
        Launched mine = new Launched(call.id(), program.description());
        launched.put(id, mine);
        programs.run(companion, id, program.code(), program.description(), () -> {
            if (program.runInBackground() && mine.route == Route.FOREGROUND) {
                mine.route = Route.LATE;
                landed.accept(SerialCalls.Settled.of(ToolOutcome.success("Program " + id + " is running in the "
                        + "background. Its receipt arrives as an <event kind=\"program_ended\"> when it ends; there "
                        + "is no need to check on it or wait.")));
            }
        }, outcome -> {
            launched.remove(id);
            if (mine.route == Route.FOREGROUND) {
                landed.accept(new SerialCalls.Settled(outcome.receipt(), outcome.ending(), outcome.calls(), null));
            } else {
                lateEnd.ended(id, program.description(), outcome);
            }
        });
    }

    /** 派出这次工具调用的那段程序(编号与账);这次调用没有派程序是 null。 */
    private Map.Entry<String, Launched> launchedBy(String callId) {
        return launched.entrySet().stream().filter(program -> program.getValue().callId.equals(callId)).findFirst()
                .orElse(null);
    }

    /** 一个调用的回报口:记一笔,交给 {@code done};在飞时它也是 {@link #preempt} 用的那一个。 */
    private java.util.function.Consumer<SerialCalls.Settled> landing(LlmToolCall call,
                                                                     java.util.function.Consumer<SerialCalls.Settled> done) {
        java.util.function.Consumer<SerialCalls.Settled> landed = settled -> {
            if (inFlightDone != null && call == calls.inFlight()) {
                inFlightDone = null;
                inFlightTool = null;
            }
            Constants.LOG.info("[numen-dispatch#{}] result id={} {} → {}, {} chars",
                    companion, call.id(), call.name(), ToolOutcome.failed(settled.result()) ? "failed" : "ok",
                    settled.result().length());
            done.accept(settled);
        };
        inFlightDone = landed;
        return landed;
    }
}
