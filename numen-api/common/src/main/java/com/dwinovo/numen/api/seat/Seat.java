package com.dwinovo.numen.api.seat;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.agent.inbox.EventQueue;
import com.dwinovo.numen.api.agent.loop.Program;
import com.dwinovo.numen.api.script.Modules;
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
 * 一只同伴的座位:服务端这头记着的、连接来来去去之间不变的东西。发件箱(事件留到确认)、座位此刻坐在哪条连接上、经座位跑着的程序、
 * 最后一次告诉客户端的目录版本。它活到服务器关或她被遣散;客户端断线只是座位上没人({@link #detach}),事件继续攒在发件箱里,
 * 重连后补上。
 *
 * <h2>断线与程序</h2>
 * 经座位起的程序在连接断开时当场切断,程序的结局留着:等结局到了,作为一条 {@code program_stopped} 事件进发件箱
 * ({@link SeatEvent#outcome}),客户端重连时随续传补上,而不是丢掉。身体的去留照 body 0008,座位不管。
 *
 * <p>线程:状态由 {@code this} 守着;和世界打交道的部分在服务端主线程上({@link SeatWorld#main})。
 */
final class Seat {

    /** 发件箱最多留几条没确认的事件。 */
    static final int OUTBOX_CAP = 1000;

    /** 一段经座位起的程序,等它的结局。 */
    private static final class Run {
        final String program;
        final SeatConnection by;
        final CompletableFuture<ProgramResult> answer = new CompletableFuture<>();
        /** 起它的连接断了:结局不再答复给那条连接,留进发件箱。 */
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
    private final Outbox outbox;
    private final Map<String, Run> running = new HashMap<>();
    private SeatConnection attached;
    /** 最后一次告诉客户端的目录版本。 */
    private String told = "";

    Seat(Seats seats, UUID companion, UUID owner) {
        this.seats = seats;
        this.companion = companion;
        this.owner = owner;
        this.outbox = new Outbox(OUTBOX_CAP, dropped -> Constants.LOG.warn("[numen-seat] {} did not acknowledge event {} "
                + "({}) in time and {} newer ones, so it is dropped from the outbox", companion, dropped.seq(),
                dropped.type(), OUTBOX_CAP));
    }

    // ---- 坐上与离开 ----

    /** 坐在这个座位上的连接;没人坐是 null。 */
    synchronized SeatConnection connection() {
        return attached;
    }

    /**
     * 连接坐上座位,把序号在 {@code lastSeq} 之后的事件按先后补给它。报来的序号比服务端发过的还大,是服务端重启之前的:作废,从头补。
     * 原来坐着别的连接的,它先下座(它起的程序切断)。
     */
    Opened attach(SeatConnection connection, long lastSeq) {
        SeatConnection previous = connection();
        if (previous != null && previous != connection) {
            evict(previous, SeatErrors.DISPLACED);
        }
        String version = version();
        synchronized (this) {
            attached = connection;
            told = version;
            boolean reset = lastSeq > outbox.last();
            for (SeatEvent event : outbox.after(reset ? 0 : lastSeq)) {
                connection.send(event);
            }
            seats.occupancyChanged(companion);
            return new Opened(seats.generation(companion), version, outbox.last(), outbox.first(), reset);
        }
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

    /** 服务端发出了一条事件(主线程):盖上序号、代数与她此刻的样子,进发件箱,坐着的连接马上收到。 */
    void publish(EventQueue.Entry entry) {
        SeatWorld world = seats.world();
        add(SeatEvent.of(companion, seats.generation(companion), entry, world.gameTime(), world.dayTime()));
    }

    /** 别人对她说的话到了(主线程):和别的事件同一个发件箱,多带着谁说的、在哪儿说的。 */
    void publish(EventQueue.Entry entry, com.dwinovo.numen.api.talk.Spoken spoken) {
        SeatWorld world = seats.world();
        add(SeatEvent.ofSpoken(companion, seats.generation(companion), entry, spoken, world.gameTime(), world.dayTime()));
    }

    private synchronized void add(SeatEvent event) {
        SeatEvent stamped = outbox.add(event);
        if (attached != null) {
            attached.send(stamped);
        }
    }

    /** 客户端收到了 {@code seq} 号及以前的。 */
    void ack(long seq) throws RpcException {
        if (seq > outbox.last()) {
            throw new RpcException(RpcError.INVALID_PARAMS, "params.seq is " + seq + ", but the last event sent was "
                    + outbox.last());
        }
        outbox.ack(seq);
    }

    // ---- 对话记录 ----

    /** 开她当前的对话记录:没有会话就起一个,读出打开它要的那几处行({@link HerRecord#open})。 */
    CompletableFuture<ConversationOpened> openConversation() {
        return database().write(tx -> HerRecord.open(tx, companion, System.currentTimeMillis()));
    }

    /**
     * 这条连接追加了几行:写进她当前的会话,落库之后推给订阅的人。只有坐着座位的连接能写,而且只写她此刻在写的那一份;别的丢弃并记一行,
     * 免得写到一份别人在写的记录里。追加的事务失败了,原因记下,这条连接被请下座位:它以为写下的行不在记录里,重新坐上座位读到的才是服务端的现状。
     */
    void append(SeatConnection by, UUID target, List<JsonObject> rows) {
        if (!holds(by, "wrote rows of")) {
            return;
        }
        database().write(tx -> {
            boolean written = HerRecord.append(tx, companion, target, rows);
            if (written) {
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

    /** 这条连接说对话接着在一个新的会话里写(清空上下文):记进数据库,订阅的人据此换到新的一份。失败同 {@link #append}。 */
    void startConversation(SeatConnection by, UUID next) {
        if (!holds(by, "started a conversation of")) {
            return;
        }
        database().write(tx -> {
            HerRecord.begin(tx, companion, next, System.currentTimeMillis());
            tx.afterCommit(() -> seats.rowsAppended(companion, next, List.of()));
            return null;
        }).whenComplete((done, failed) -> {
            if (failed != null) {
                lose(by, "start the conversation " + next, failed);
            }
        });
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
            add(SeatEvent.ofOutcome(companion, generation, entry, outcome, state.gameTime(), state.dayTime()));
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
