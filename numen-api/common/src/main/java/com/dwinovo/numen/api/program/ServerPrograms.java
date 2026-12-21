package com.dwinovo.numen.api.program;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.agent.inbox.EventQueue;
import com.dwinovo.numen.api.agent.loop.Program;
import com.dwinovo.numen.api.agent.request.RuntimeState;
import com.dwinovo.numen.script.ScriptCall;
import com.dwinovo.numen.api.store.SerialExecutor;
import com.dwinovo.numen.api.Internal;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.event.NumenEvents;
import com.dwinovo.numen.api.platform.ServerLifecycle;
import com.dwinovo.numen.api.script.Modules;
import com.dwinovo.numen.api.task.CompanionTickDispatcher;
import com.dwinovo.numen.api.task.TaskRecord;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * 在服务端跑她的 Lua 程序的<b>唯一入口</b>:座位送来的她的程序({@link LocalPrograms})、管理员的
 * {@code /numen drive <同伴> <程序>}、GameTest 与单测都经它。
 *
 * <h2>谁做什么</h2>
 * <ul>
 *   <li>{@link Program}(agent):一段程序从头到回执,在它自己的执行体上;</li>
 *   <li>{@link ProgramCalls}:一次调用在哪一端执行——{@link ServerCalls} 排进主线程的车道({@link MainQueue}),
 *       {@link ClientCalls} 向主人客户端发反向请求({@link ClientTransport}),{@link RoutedCalls} 按函数的端分流;</li>
 *   <li>{@link Modules}:这段程序能用的模块(随模组与插件发布的内置模块),程序用到一个才去读那个模块;</li>
 *   <li>这里:登记在跑的程序、准入(每位主人、全服各有上限)、把她派的活的收尾交给程序、按编号停、停、清理。</li>
 * </ul>
 *
 * <h2>一只同伴的程序并行</h2>
 * 同伴的程序互不等、互不顶:来一段受理一段,各自一条车道。冲突只在身体上,由身体槽现有的规矩管(新派的身体活顶掉正在做的那件):
 * 被顶掉的那件活的收尾归派它的那段程序,那段程序在等它的那次调用处拿到 {@code interrupted} 错误({@link Program}、{@code ScriptCall})。
 * 这里不分程序"只读"还是"要动身体"。
 *
 * <h2>线程</h2>
 * 程序与它的虚拟机在自己的线程上,服务端主线程只在每刻开头执行车道里排着的调用({@link #tick}),<b>从不等程序</b>。
 * 一段程序的回执与所有 {@code done} 回调都在服务端主线程上。
 *
 * <h2>程序等的那件活的收尾</h2>
 * 程序派了一件占身体的活,这件活的收尾归这段程序:账写进回执,不再作为事件另送给主人的大脑(一件活的收尾只说一次)。
 * 判断在发事件的那一刻、服务端主线程上做({@link NumenEvents.Watcher}),所以"归谁"和"有没有送出去"不会各说各的;程序停下之后才到的
 * 收尾由程序转交({@link Program.Port#forward})。
 */
@Internal
public final class ServerPrograms {

    /**
     * 一段跑着的程序。
     *
     * @param job 程序刚派出、正在等收尾的那件占身体的活的编号(受理的回执一到就记下,程序线程还没来得及处理);没有是 null。
     *            这一个字段既是"按编号停时一起叫停哪件活",也是"这件活的收尾归不归这段程序"({@link #claimedTask})的依据
     */
    private static final class Running {
        final UUID companion;
        final UUID owner;
        final String programId;
        final String description;
        /** 回执是给模型看的:它等着的那件活的收尾才写进回执、不再作为事件另送。 */
        final boolean reportsToModel;
        final long startedMs = System.currentTimeMillis();
        final MainQueue.Lane lane;
        /** 这段程序等着的反向请求:每刻查期限、程序结束时撤掉。 */
        final ClientCalls client;
        Program program;
        volatile String job;

        Running(UUID companion, UUID owner, String programId, String description, boolean reportsToModel,
                MainQueue.Lane lane, ClientCalls client) {
            this.companion = companion;
            this.owner = owner;
            this.programId = programId;
            this.description = description;
            this.reportsToModel = reportsToModel;
            this.lane = lane;
            this.client = client;
        }

        /** 收尾归这段程序的那件活;没有是 null。 */
        String claimedTask() {
            return reportsToModel ? job : null;
        }
    }

    /**
     * 一次跑程序的请求。
     *
     * @param programId      这段程序的编号({@link Program#newId}),同一只同伴名下不重;座位上的路由、这里的登记、
     *                       {@code <running_program>}、{@code program_ended}、{@code numen.stop} 都用它
     * @param description    她写的这段程序做什么的那一句(管理员的 drive 是它的标签):{@code <running_program>} 与它的
     *                       {@code program_ended} 事件读它
     * @param modules        这段程序能用的模块
     * @param reportsToModel 回执是给模型看的(她的大脑、GameTest 与单测里扮大脑的):程序等着的那件活的收尾就写进回执,
     *                       不再作为事件另送。管理员的 drive 没有模型读回执,它派的活的收尾照常作为事件送到她手里
     */
    public record Request(String programId, String code, String description, Modules modules,
                          boolean reportsToModel) {}

    /**
     * 按编号停下了一段程序。
     *
     * @param programId 被停的程序
     * @param job       一起叫停的身体活(它正等着、也确实是槽里在做的那件);没有是 null
     */
    public record Stopped(String programId, String job) {}

    private static final MainQueue QUEUE = new MainQueue();
    /** 在跑的程序,按同伴,各条按开跑先后;一只同伴没有程序在跑就没有这一项。增删在 {@code RUNNING} 的锁里。 */
    private static final Map<UUID, List<Running>> RUNNING = new ConcurrentHashMap<>();
    /**
     * 每只同伴程序的车道:程序摘了登记之后,它的回执还在车道里排着,{@link #pump(UUID)} 从这里找到它。车道排空并关闭了就撤掉
     * (下一段程序登记时顺手清)。
     */
    private static final Map<UUID, List<MainQueue.Lane>> LANES = new ConcurrentHashMap<>();
    /**
     * 每段程序的执行体各占一条守护线程(这一代没有虚拟线程):停在等结果上只占它自己那一条,主线程永远不等它;
     * 空闲的线程回收,不拦着进程退出。
     */
    private static final Executor THREADS = Executors.newCachedThreadPool(new java.util.concurrent.ThreadFactory() {
        private final java.util.concurrent.atomic.AtomicInteger next = new java.util.concurrent.atomic.AtomicInteger();

        @Override
        public Thread newThread(Runnable task) {
            Thread thread = new Thread(task, "numen-program-" + next.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        }
    });
    /** 服务器刻数,{@link #tick} 每刻加一:反向请求的期限({@link ProgramLimits#CLIENT_ANSWER_TICKS})按它量。 */
    private static volatile long ticks;

    static {
        NumenEvents.watch(ServerPrograms::watch);
        ServerLifecycle.onStopped(ServerPrograms::dropAll);
    }

    private ServerPrograms() {}

    /**
     * 跑一段程序。受理就当场 {@code accepted}(服务端主线程上),之后结局({@link Program.Outcome})经 {@code ended} 恰好交回一次,
     * 也在服务端主线程上:跑完的回执,或被按编号停、被切断的回执。主人或全服到了并发上限,当场只有 {@code ended},一张失败的回执,
     * 没有 {@code accepted}。同伴自己在跑的程序一样算在上限里。
     *
     * @param her       她的身体;没有世界的单测是 null
     * @param companion 她的 UUID
     * @param owner     主人的 UUID:并发上限按他算
     * @param transport 反向请求怎么到主人的客户端
     * @param observer  看着它的每次调用
     * @throws IllegalStateException 这只同伴名下已有同编号的程序在跑:编号由起程序的一方取,重了是它的错
     */
    public static void run(NumenPlayer her, UUID companion, UUID owner, Request request, ClientTransport transport,
                           CallObserver observer, Runnable accepted, Consumer<Program.Outcome> ended) {
        String refused;
        synchronized (RUNNING) {
            if (find(companion, request.programId()) != null) {
                throw new IllegalStateException("program " + request.programId() + " of " + companion
                        + " is already running");
            }
            refused = admit(owner);
            if (refused == null) {
                begin(her, companion, owner, request, transport, observer, ended);
            }
        }
        if (refused != null) {
            ended.accept(Program.Outcome.refused(refused));
            return;
        }
        accepted.run();
    }

    /**
     * 这段程序登记成这只同伴在跑的一段并开跑({@link #RUNNING} 的锁里:登记、造程序、让它开跑是一步,看见它登记的人一定也看见
     * 它的程序、之后叫它停的一定排在它开跑之后)。
     */
    private static void begin(NumenPlayer her, UUID companion, UUID owner, Request request, ClientTransport transport,
                              CallObserver observer, Consumer<Program.Outcome> ended) {
        MainQueue.Lane lane = QUEUE.lane();
        ClientCalls client = new ClientCalls(companion, lane, transport, () -> ticks);
        Running running = new Running(companion, owner, request.programId(), request.description(),
                request.reportsToModel(), lane, client);
        ProgramCalls calls = new ObservedCalls(new RoutedCalls(
                new ServerCalls(her, companion, lane, task -> running.job = task), client), observer);
        Constants.LOG.info("[numen-program] {} runs {} on the server for {} ({} chars)", companion, request.programId(),
                owner, request.code().length());
        running.program = new Program(request.programId(), request.code(),
                new ProgramPort(her, request.modules(), calls), new SerialExecutor(THREADS), outcome -> {
                    // 程序以任何方式结束(跑完、出错、停下、切断、主人断线)都经这里:它等着的反向请求在这一处撤掉
                    client.close();
                    // 排回执与摘登记在同一把锁里做完:看登记的人(准入、idle、running)要么看见它还在跑、回执还没排,
                    // 要么看见它不在了、回执已经排着;先摘登记再排回执,主线程执行回执时(不拿这把锁)它已经不在登记里
                    synchronized (RUNNING) {
                        RUNNING.computeIfPresent(companion, (id, mine) -> {
                            mine.remove(running);
                            return mine.isEmpty() ? null : mine;
                        });
                        lane.post(() -> {
                            observer.ended(outcome);
                            ended.accept(outcome);
                        });
                        lane.close();
                    }
                });
        RUNNING.computeIfAbsent(companion, id -> new CopyOnWriteArrayList<>()).add(running);
        LANES.compute(companion, (id, lanes) -> {
            List<MainQueue.Lane> kept = lanes == null ? new CopyOnWriteArrayList<>() : lanes;
            kept.removeIf(MainQueue.Lane::finished);
            kept.add(lane);
            return kept;
        });
        running.program.start();
    }

    /**
     * 服务端自己起的一段程序(管理员的 {@code /numen drive}):用她能用的模块;
     * 它调的客户端函数照样向她的主人的客户端发反向请求(主人不在线就是一条失败)。整张回执经 {@code receipt} 交回一次。
     *
     * @param tag       程序的标签,日志里认它,也是它的描述
     * @param transport 反向请求怎么到主人的客户端
     */
    public static void launch(NumenPlayer her, String tag, String code, ClientTransport transport,
                              Consumer<String> receipt) {
        UUID owner = her.getOwnerUuid() != null ? her.getOwnerUuid() : her.getUUID();
        run(her, her.getUUID(), owner, new Request(Program.newId(), code, tag, Modules.of(her.getUUID()), false),
                transport, CallObserver.NONE, () -> { }, outcome -> receipt.accept(outcome.receipt()));
    }

    /** 能不能再开一段:不能就是给模型的那句话。同伴自己的程序一样算在上限里。 */
    private static String admit(UUID owner) {
        long mine = RUNNING.values().stream().flatMap(List::stream).filter(r -> r.owner.equals(owner)).count();
        if (mine >= ProgramLimits.PER_OWNER) {
            return mine + " programs of yours are running on the server, the most one owner may have at a time ("
                    + ProgramLimits.PER_OWNER + "); wait for one to end";
        }
        if (RUNNING.values().stream().mapToInt(List::size).sum() >= ProgramLimits.SERVER_WIDE) {
            return "the server is running as many programs as it allows (" + ProgramLimits.SERVER_WIDE
                    + "); try again in a moment";
        }
        return null;
    }

    /** 这只同伴名下编号为 {@code programId} 的在跑的程序;没有是 null。 */
    private static Running find(UUID companion, String programId) {
        List<Running> mine = RUNNING.get(companion);
        return mine == null ? null : mine.stream().filter(r -> r.programId.equals(programId)).findFirst().orElse(null);
    }

    /** 服务端发出了一条事件(发事件的那一刻、主线程上):是她在跑的哪一段程序派的活的收尾,就交给它。 */
    private static boolean watch(UUID companion, EventQueue.Entry entry) {
        List<Running> mine = RUNNING.get(companion);
        ScriptCall.Finish finish = mine == null ? null : NumenEvents.finishOf(entry);
        if (finish == null) {
            return false;
        }
        for (Running running : mine) {
            if (finish.task().equals(running.claimedTask())) {
                running.job = null;
                running.program.taskFinished(entry);
                return true;
            }
        }
        return false;
    }

    /** 每个服务器刻开头调一次:在预算里执行程序排着的服务端调用,并让等主人客户端答复超了期限的反向请求失败。 */
    public static void tick() {
        ticks++;
        QUEUE.drain(ProgramLimits.TICK_NANOS_ALL, ProgramLimits.TICK_NANOS_PER_PROGRAM);
        RUNNING.values().forEach(mine -> mine.forEach(r -> r.client.expire()));
    }

    /**
     * 没有服务器刻的地方(单测)推进:不看预算,把排着的调用都执行掉。
     *
     * @return 执行了几个调用
     */
    public static int pump() {
        return QUEUE.drainAll();
    }

    /**
     * 替这一只同伴的程序推进(GameTest 的用例在主线程上要当场读到回执):不看预算,执行她每段程序的车道此刻排着的调用
     * (摘了登记、回执还排着的也在内),别的同伴的不碰。
     *
     * @return 执行了几个调用
     */
    public static int pump(UUID companion) {
        List<MainQueue.Lane> lanes = LANES.get(companion);
        if (lanes == null) {
            return 0;
        }
        int ran = 0;
        for (MainQueue.Lane lane : lanes) {
            ran += QUEUE.drain(lane);
        }
        return ran;
    }

    /** 从此按 {@code meter} 量服务端调用花的预算:GameTest 服务器换成按调用次数计的({@link MainQueue#meter})。 */
    public static void meter(MainQueue.Meter meter) {
        QUEUE.meter(meter);
    }

    /**
     * 这具身体上的程序此刻是不是都停在等外面的事(一次调用的结果、她派的活收尾)上:没有程序在跑,或者每一段都没有任何活在做。
     * 没有服务器刻的地方(单测、GameTest 的用例)推进车道时据此知道什么时候不用再推了:先看这个、再 {@link #pump},
     * 闲着又没有调用可执行才算停稳。
     */
    public static boolean idle(UUID companion) {
        synchronized (RUNNING) {
            List<Running> mine = RUNNING.get(companion);
            return mine == null || mine.stream().allMatch(r -> r.program.idle());
        }
    }

    /**
     * 有没有程序此刻还在自己的线程上算(执行体上有活在做或排着):有就是一句说明,点出是哪几具身体,都停在等服务端的事上是
     * {@code null}。只读。
     */
    public static String busy() {
        List<UUID> computing;
        synchronized (RUNNING) {
            computing = RUNNING.values().stream().flatMap(List::stream).filter(r -> !r.program.idle())
                    .map(r -> r.companion).distinct().toList();
        }
        return computing.isEmpty() ? null : "programs still computing on " + computing;
    }

    /** 这具身体上此刻有没有程序在跑。 */
    public static boolean running(UUID companion) {
        synchronized (RUNNING) {
            return RUNNING.containsKey(companion);
        }
    }

    /**
     * 她在跑的程序此刻的样子,按开跑先后,{@code <running_program>} 与 {@code numen.tasks()} 照它写;没有程序在跑是空表。
     */
    public static List<RuntimeState.RunningProgram> view(UUID companion) {
        List<Running> mine = RUNNING.get(companion);
        return mine == null ? List.of() : mine.stream().map(r -> new RuntimeState.RunningProgram(r.programId,
                r.description, r.startedMs, r.program.calls(), r.claimedTask())).toList();
    }

    /**
     * 这一轮被切断:这段程序当场停下({@code stopBody} 见 {@link Program#cancel})。不是在跑的程序(已经结束了)不理。
     */
    public static void cutOff(UUID companion, String programId, boolean stopBody) {
        Running running = find(companion, programId);
        if (running != null) {
            running.program.cancel(Program.CUT_OFF, stopBody);
        }
    }

    /**
     * 按编号停下她的一段程序({@code numen.stop}):程序当场停下;它正等着的那件身体活若确实是槽里在做的那件,一起叫停
     * ({@link CompanionTickDispatcher#stopActive}),回执照实说。服务端主线程。
     *
     * @param cause 谁叫停的:写进程序的回执,叫停身体活时也是那件活的停因
     * @return 停了什么;她没有这个编号的程序在跑是 null
     */
    public static Stopped stop(NumenPlayer her, String programId, TaskRecord.StopCause cause) {
        Running running = find(her.getUUID(), programId);
        if (running == null) {
            return null;
        }
        TaskRecord<?> active = CompanionTickDispatcher.currentTaskFor(her.getUUID());
        String job = running.job;
        boolean stopBody = job != null && active != null && job.equals(active.publicId());
        if (stopBody) {
            CompanionTickDispatcher.stopActive(her, cause);
        }
        running.program.cancel(cause.words(), stopBody);
        return new Stopped(programId, stopBody ? job : null);
    }

    /** 这具身体离开世界:在跑的程序收掉(它们等的活已由任务槽收尾)。 */
    public static void stop(NumenPlayer her) {
        cancelAll(her.getUUID());
    }

    /** 她的主人不在场了({@code OwnerPresence}):她在跑的程序收掉。 */
    public static void ownerGone(UUID companion) {
        cancelAll(companion);
    }

    /** 她的程序全部切断。 */
    private static void cancelAll(UUID companion) {
        List<Running> mine = RUNNING.get(companion);
        if (mine != null) {
            mine.forEach(r -> r.program.cancel(Program.CUT_OFF, false));
        }
    }

    /** 服务器停了:所有程序收掉,排着的调用作废。 */
    private static void dropAll() {
        Set.copyOf(RUNNING.keySet()).forEach(ServerPrograms::cancelAll);
        RUNNING.clear();
        LANES.clear();
        QUEUE.clear();
    }
}
