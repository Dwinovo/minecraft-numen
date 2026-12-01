package com.dwinovo.numen.api.seat;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.agent.inbox.EventQueue;
import com.dwinovo.numen.api.agent.memory.NoteBook;
import com.dwinovo.numen.api.agent.loop.Program;
import com.dwinovo.numen.api.script.Modules;
import com.dwinovo.numen.api.task.Schedule;
import com.dwinovo.numen.api.event.NumenEvents;
import com.dwinovo.numen.mcp.rpc.RpcError;
import com.dwinovo.numen.mcp.rpc.RpcException;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;

/**
 * 一只同伴的座位:服务端这头记着的、连接来来去去之间不变的东西。座位此刻坐在哪条连接上、经座位跑着的程序、
 * 最后一次告诉客户端的目录版本。它活到服务器关或她被遣散;客户端断线只是座位上没人({@link #detach}),事件照样存进她的队列
 * ({@link HerQueue}),重连时随快照一起交回。
 *
 * <h2>断线与程序</h2>
 * 经座位起的程序在连接断开时当场切断,程序的结局留着:等结局到了,作为一条 {@code program_stopped} 事件存进她的队列
 * ({@link SeatEvent#outcome}),客户端重连时随快照补上,而不是丢掉。身体的去留照 body 0008,座位不管。
 *
 * <p>线程:状态由 {@code this} 守着;和世界打交道的部分在服务端主线程上({@link SeatWorld#main})。
 */
final class Seat {

    /** 一段经座位起的程序,等它的结局。 */
    private static final class Run {
        final String program;
        final SeatConnection by;
        final CompletableFuture<ProgramResult> answer = new CompletableFuture<>();
        /** 起它的连接断了:结局不再答复给那条连接,存进她的队列。 */
        boolean detached;

        Run(String program, SeatConnection by) {
            this.program = program;
            this.by = by;
        }
    }

    private final Seats seats;
    final UUID companion;
    /** 她的创建者:只有他的连接坐得上。 */
    final UUID owner;
    private final Map<String, Run> running = new HashMap<>();
    private SeatConnection attached;
    /** 最后一次告诉客户端的目录版本。 */
    private String told = "";

    Seat(Seats seats, UUID companion, UUID owner) {
        this.seats = seats;
        this.companion = companion;
        this.owner = owner;
    }

    // ---- 坐上与离开 ----

    /** 坐在这个座位上的连接;没人坐是 null。 */
    synchronized SeatConnection connection() {
        return attached;
    }

    /**
     * 连接坐上座位:一个事务里读出她此刻的全部状态(对话记录要重放的行、队列里的全部条目、记忆的索引;没有会话先起一个),座位在同一条车道上交到这条连接手里,
     * 所以快照之后存下的事件都会发给它,快照里的不会再发。原来坐着别的连接的,它先下座(它起的程序切断)。
     */
    CompletableFuture<Opened> attach(SeatConnection connection) {
        String version = version();
        return seats.world().database().write(tx -> {
            ConversationOpened record = HerRecord.open(tx, companion, System.currentTimeMillis());
            List<SeatEvent> queue = HerQueue.snapshot(tx, companion);
            List<NoteBook.Header> memory = HerMemory.index(tx, companion);
            tx.afterCommit(() -> take(connection, version));
            return new Opened(seats.generation(companion), version, record, queue, memory,
                    seats.world().timers().schedules(companion));
        });
    }

    private void take(SeatConnection connection, String version) {
        SeatConnection previous = connection();
        if (previous != null && previous != connection) {
            evict(previous, SeatErrors.DISPLACED);
        }
        synchronized (this) {
            attached = connection;
            told = version;
        }
        seats.occupancyChanged(companion);
    }

    /**
     * 这条连接被请下座位:它不再坐这只同伴的座位,经它起的程序切断,并告诉它({@link SeatMethods#SEAT_LOST})好让它重新坐上。
     * 被别的连接顶替与它的追加没能落库都走这一条;要坐上座位的那条连接自己不会被告知。
     */
    void evict(SeatConnection connection, String reason) {
        connection.release(companion);
        detach(connection);
        connection.lost(companion, reason);
    }

    /**
     * 这条连接离开座位(断线、被别的连接顶替):经它起、还在跑的程序当场切断,结局留着。不是坐着的那条连接不理。
     */
    void detach(SeatConnection connection) {
        List<Run> cut = new ArrayList<>();
        synchronized (this) {
            if (attached != connection) {
                return;
            }
            attached = null;
            seats.occupancyChanged(companion);
            for (Run run : running.values()) {
                if (run.by == connection && !run.detached) {
                    run.detached = true;
                    cut.add(run);
                }
            }
        }
        for (Run run : cut) {
            run.answer.cancel(true);   // 等答复的那个处理线程不必再等:答复没有去处了
            seats.world().main().execute(() -> seats.world().programs().cutOff(companion, run.program, false));
        }
    }

    // ---- 事件 ----

    /** 存进她队列的事件已经提交了:坐着的连接马上收到,挤掉了条目的话先告诉它。 */
    synchronized void sent(HerQueue.Pushed pushed) {
        if (attached == null) {
            return;
        }
        if (!pushed.evicted().isEmpty()) {
            attached.dropped(companion, pushed.evicted());
        }
        pushed.stored().forEach(attached::send);
    }

    // ---- 对话记录 ----

    /**
     * 这条连接追加了几行:写进她当前的会话,落库之后推给订阅的人。只有坐着座位的连接能写,而且只写她此刻在写的那一份;别的丢弃并记一行,
     * 免得写到一份别人在写的记录里。行和它们消化掉的队列条目({@code consumed})在一个事务里进、一起不进。追加的事务失败了,原因记下,
     * 这条连接被请下座位:它以为写下的行不在记录里、取走的条目不在队列里,重新坐上座位读到的才是服务端的现状。
     */
    void append(SeatConnection by, UUID target, List<JsonObject> rows, List<Long> consumed) {
        if (!holds(by, "wrote rows of")) {
            return;
        }
        database().write(tx -> {
            boolean written = HerRecord.append(tx, companion, target, rows);
            if (written) {
                HerQueue.consume(tx, companion, consumed);
                tx.afterCommit(() -> seats.rowsAppended(companion, target, rows));
            }
            return written;
        }).whenComplete((written, failed) -> {
            if (failed != null) {
                lose(by, "append rows to the conversation " + target, failed);
            } else if (!written) {
                Constants.LOG.warn("[numen-seat] dropped {} row(s) from {} for the conversation {} of {}: it is not the one she is writing",
                        rows.size(), by.player, target, companion);
            }
        });
    }

    /** 这条连接说对话接着在一个新的会话里写(清空上下文):记进数据库,随它消化掉的条目一起离开队列,订阅的人据此换到新的一份。失败同 {@link #append}。 */
    void startConversation(SeatConnection by, UUID next, List<Long> consumed) {
        if (!holds(by, "started a conversation of")) {
            return;
        }
        database().write(tx -> {
            HerRecord.begin(tx, companion, next, System.currentTimeMillis());
            HerQueue.consume(tx, companion, consumed);
            tx.afterCommit(() -> seats.rowsAppended(companion, next, List.of()));
            return null;
        }).whenComplete((done, failed) -> {
            if (failed != null) {
                lose(by, "start the conversation " + next, failed);
            }
        });
    }

    /** 这条连接说这几条队列条目没有伴随任何行就离开了队列(丢掉的旁听、她自己执行的整理命令)。失败同 {@link #append}。 */
    void consume(SeatConnection by, List<Long> consumed) {
        if (!holds(by, "consumed queue entries of")) {
            return;
        }
        database().write(tx -> {
            HerQueue.consume(tx, companion, consumed);
            return null;
        }).whenComplete((done, failed) -> {
            if (failed != null) {
                lose(by, "remove the consumed entries from the queue", failed);
            }
        });
    }

    /**
     * 这条连接交来几条要存进她队列的话(主人说的、命令、目标续跑……):校验过、盖上此刻的时间,一个事务里存下。
     * 存下的事件和服务端自己发的一样发给坐着的连接。
     *
     * @return 存下的条目的编号,按交来的先后
     */
    CompletableFuture<List<Long>> push(SeatConnection by, List<EventQueue.Entry> entries) throws Exception {
        if (!holds(by, "pushed queue entries of")) {
            throw SeatErrors.noSeat(companion);
        }
        List<SeatEvent> events = seats.onMain(() -> entries.stream().map(entry -> SeatEvent.of(companion,
                seats.generation(companion), entry, seats.world().gameTime(), seats.world().dayTime())).toList());
        return seats.store(companion, events).thenApply(pushed -> pushed.stream()
                .flatMap(p -> p.stored().stream()).map(SeatEvent::seq).toList());
    }

    // ---- 记忆 ----

    /** 这条连接放进一条记忆。失败同 {@link #append}:记下原因、这条连接被请下座位,重新坐上来读到的才是服务端的现状。 */
    void putMemory(SeatConnection by, NoteBook.Note note) {
        writeMemory(by, "put a memory", tx -> HerMemory.put(tx, companion, note, System.currentTimeMillis()));
    }

    void forgetMemory(SeatConnection by, String name) {
        writeMemory(by, "forget a memory", tx -> HerMemory.forget(tx, companion, name));
    }

    void clearMemory(SeatConnection by) {
        writeMemory(by, "clear her memories", tx -> HerMemory.clear(tx, companion));
    }

    private void writeMemory(SeatConnection by, String what, java.util.function.Consumer<com.dwinovo.numen.api.db.Tx> change) {
        if (!holds(by, "changed the memories of")) {
            return;
        }
        database().write(tx -> {
            change.accept(tx);
            return null;
        }).whenComplete((done, failed) -> {
            if (failed != null) {
                lose(by, what, failed);
            }
        });
    }

    /** 一条记忆的整条;没有这一条是 {@code null}。 */
    CompletableFuture<NoteBook.Note> getMemory(String name) {
        return database().read(reads -> HerMemory.get(reads, companion, name).orElse(null));
    }

    /** 她全部的记忆,带正文。 */
    CompletableFuture<List<NoteBook.Note>> allMemories() {
        return database().read(reads -> HerMemory.all(reads, companion));
    }

    /** 旧文件里的记忆交上来,她在服务端一条记忆也没有才收;答复收了几条。 */
    CompletableFuture<Integer> handoverMemories(SeatConnection by, List<NoteBook.Note> notes) {
        if (!holds(by, "handed over memories of")) {
            return CompletableFuture.failedFuture(SeatErrors.noSeat(companion));
        }
        return database().write(tx -> HerMemory.handover(tx, companion, notes, System.currentTimeMillis()));
    }

    // ---- 主人的日程 ----

    /**
     * 这条连接存一条日程(新增或改):校验与存放在 {@link com.dwinovo.numen.api.task.Timers},从此刻起算下次到点。
     *
     * @throws IllegalArgumentException 办不成,原因给主人看
     */
    Schedule putSchedule(SeatConnection by, String id, String words, long every) throws Exception {
        if (!holds(by, "put a schedule of")) {
            throw SeatErrors.noSeat(companion);
        }
        long now = seats.onMain(() -> seats.world().gameTime());
        return seats.world().timers().putSchedule(companion, id, words, every, now);
    }

    /** 这条连接删一条日程;有这一条才返回 true。 */
    boolean deleteSchedule(SeatConnection by, String id) throws Exception {
        if (!holds(by, "deleted a schedule of")) {
            throw SeatErrors.noSeat(companion);
        }
        return seats.world().timers().deleteSchedule(companion, id);
    }

    /** 旧文件里的日程交上来,服务端还没有主人给她定的日程才收;返回收了几条。 */
    int handoverSchedules(SeatConnection by, List<Schedule> old) throws Exception {
        if (!holds(by, "handed over schedules of")) {
            throw SeatErrors.noSeat(companion);
        }
        return seats.world().timers().handOver(companion, old);
    }

    /** 她此刻全部的日程。 */
    List<Schedule> schedules() {
        return seats.world().timers().schedules(companion);
    }

    /** 当前对话记录的原文,一行一条 JSON。 */
    CompletableFuture<String> readConversation() {
        return database().read(reads -> HerRecord.text(reads, companion));
    }

    private com.dwinovo.numen.api.db.Database database() {
        return seats.world().database();
    }

    private synchronized boolean holds(SeatConnection by, String what) {
        if (attached == by) {
            return true;
        }
        Constants.LOG.warn("[numen-seat] {} {} {} without holding her seat; dropped", by.player, what, companion);
        return false;
    }

    private void lose(SeatConnection by, String what, Throwable failed) {
        Constants.LOG.error("[numen-seat] cannot {} for {}; her seat is taken from {} so that it reads the record again",
                what, companion, by.player, failed);
        evict(by, SeatErrors.WRITE_FAILED);
    }

    // ---- 目录 ----

    /** 此刻的目录,并记下告诉过客户端的版本。 */
    JsonObject catalog() {
        JsonObject catalog = seats.world().catalog(companion);
        synchronized (this) {
            told = catalog.get("version").getAsString();
        }
        return catalog;
    }

    private String version() {
        return seats.world().catalog(companion).get("version").getAsString();
    }

    /** 注册表变了:目录版本和告诉过客户端的不同,就通知坐着的连接再取一次。 */
    void catalogMayHaveChanged() {
        String version = version();
        SeatConnection to;
        synchronized (this) {
            if (attached == null || version.equals(told)) {
                return;
            }
            told = version;
            to = attached;
        }
        to.catalogChanged(companion, version);
    }

    // ---- 程序 ----

    /**
     * 经座位跑一段程序,等到结局。代数在主线程上核对(身体进世界也在那里记账),对不上不起程序。
     *
     * @throws RpcException 这条连接没有坐着座位、程序编号已在跑、代数对不上
     */
    ProgramResult run(SeatConnection by, String program, long believed, String code, UUID keeper) throws Exception {
        Run run = new Run(program, by);
        synchronized (this) {
            if (attached != by) {
                throw SeatErrors.noSeat(companion);
            }
            if (running.putIfAbsent(program, run) != null) {
                throw new RpcException(RpcError.INVALID_PARAMS, "a program named " + program
                        + " is already running on this seat");
            }
        }
        seats.world().main().execute(() -> start(run, believed, code, keeper));
        try {
            return run.answer.get();
        } catch (ExecutionException failed) {
            if (failed.getCause() instanceof Exception e) {
                throw e;
            }
            throw failed;
        }
    }

    private void start(Run run, long believed, String code, UUID keeper) {
        long actual = seats.generation(companion);
        synchronized (this) {
            if (run.detached) {
                running.remove(run.program, run);
                return;
            }
            if (believed != actual) {
                running.remove(run.program, run);
                run.answer.completeExceptionally(SeatErrors.staleGeneration(believed, actual));
                return;
            }
        }
        seats.world().programs().run(companion, run.program, code, Modules.of(companion), keeper,
                outcome -> finished(run, outcome));
    }

    private void finished(Run run, Program.Outcome outcome) {
        SeatWorld world = seats.world();
        SeatState state = world.state(companion);
        long generation = seats.generation(companion);
        synchronized (this) {
            running.remove(run.program, run);
            if (!run.detached) {
                run.answer.complete(new ProgramResult(run.program, outcome, generation, state));
                return;
            }
            EventQueue.Entry entry = NumenEvents.programStopped(world.dayTime(), run.program, outcome.message(),
                    System.currentTimeMillis());
            seats.store(companion, List.of(SeatEvent.ofOutcome(companion, generation, entry, outcome, state.gameTime(), state.dayTime())));
        }
    }

    /** 叫程序停在调用之间。 */
    void interrupt(String program, String why) {
        seats.world().main().execute(() -> seats.world().programs().interrupt(companion, program, why));
    }

    /** 当场切断程序。 */
    void cut(String program, boolean stopBody) {
        seats.world().main().execute(() -> seats.world().programs().cutOff(companion, program, stopBody));
    }

    /** 叫停身体上在跑的活。 */
    SeatState stopBody() throws Exception {
        return seats.onMain(() -> {
            seats.world().programs().stopBody(companion);
            return seats.world().state(companion);
        });
    }
}
