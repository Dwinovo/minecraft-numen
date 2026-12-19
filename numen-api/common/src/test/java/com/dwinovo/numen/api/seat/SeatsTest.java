package com.dwinovo.numen.api.seat;

import com.dwinovo.numen.api.agent.inbox.EventQueue;
import com.dwinovo.numen.api.agent.loop.Program;
import com.dwinovo.numen.script.ScriptCall;
import com.dwinovo.numen.mcp.rpc.RpcException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 座位:谁坐得上、方法怎么映射到世界、事件的序号与确认与续传、代数、断线切断程序并在重连时补上结局。
 * 客户端与服务端经进程内的管道({@link SeatPipe})说话,消息照线上的样子过一遍。
 */
@Tag("mc")
class SeatsTest {

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID STRANGER = UUID.fromString("00000000-0000-0000-0000-00000000000b");
    private static final UUID HER = UUID.fromString("00000000-0000-0000-0000-0000000000c1");

    private static final Executor THREADS = Executors.newVirtualThreadPerTaskExecutor();

    private StubSeatWorld world;
    private Seats seats;
    private SeatPipe pipe;
    private SeatClient client;
    private List<SeatEvent> events;

    @BeforeEach
    void wire() {
        world = new StubSeatWorld().createdBy(HER, OWNER);
        seats = new Seats(world, THREADS);
        pipe = SeatPipe.connect(seats, OWNER, Runnable::run, THREADS);
        client = pipe.client();
        events = new CopyOnWriteArrayList<>();
        client.onEvent(events::add);
    }

    @AfterEach
    void unplug() {
        seats.clear();
        world.close();
    }

    private static <T> T get(CompletableFuture<T> future) throws Exception {
        return future.get(10, TimeUnit.SECONDS);
    }

    /** 请求以 JSON-RPC 错误收场:错误码。 */
    private static int refusedWith(CompletableFuture<?> future) throws Exception {
        ExecutionException failed = assertThrows(ExecutionException.class, () -> get(future));
        return assertInstanceOf(RpcException.class, failed.getCause()).error().code();
    }

    private static void await(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + 10_000_000_000L;
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("it did not happen in ten seconds");
            }
            Thread.sleep(2);
        }
    }

    private static EventQueue.Entry entry(String text) {
        return new EventQueue.Entry("hungry", text, 5L, true);
    }

    private static Program.Outcome outcome(String message) {
        return new Program.Outcome("{\"success\":true,\"message\":\"" + message + "\"}",
                new ScriptCall.Ending(ScriptCall.Status.OK, null),
                List.of(new ScriptCall.Called("plugin.status.self", "plugin.status.self()", null, null)));
    }

    private static Program.Outcome stopped(String message) {
        return new Program.Outcome("{\"success\":false,\"message\":\"" + message + "\"}",
                new ScriptCall.Ending(ScriptCall.Status.STOPPED, null),
                List.of(new ScriptCall.Called("plugin.status.self", "plugin.status.self()", null, null)));
    }

    // ---- 谁坐得上 ----

    @Test
    void openAnswersHerWholeStateInOneGo() throws Exception {
        seats.bodyEntered(HER);
        seats.publish(HER, entry("before she sat"));

        Opened opened = get(client.open(HER));

        assertEquals(1, opened.generation());
        assertEquals("v1", opened.catalog());
        assertEquals(List.of(), opened.conversation().opening().rows(), "a fresh companion starts a session with nothing in it");
        assertEquals(opened.conversation().conversation(), world.conversation(HER));
        assertEquals(List.of("before she sat"), opened.queue().stream().map(SeatEvent::text).toList());
        assertEquals(List.of(1L), opened.queue().stream().map(SeatEvent::seq).toList());
    }

    @Test
    void onlyTheCreatorsConnectionMaySitAndOthersAreRefusedAsIfSheWereNotThere() throws Exception {
        SeatPipe other = SeatPipe.connect(seats, STRANGER, Runnable::run, THREADS);
        assertEquals(SeatErrors.NOT_YOURS, refusedWith(other.client().open(HER)));
        assertEquals(SeatErrors.NOT_YOURS, refusedWith(client.open(UUID.randomUUID())),
                "a companion that does not exist is refused the same way");
    }

    @Test
    void aMethodOnASeatThatIsNotOpenOnThisConnectionIsRefused() throws Exception {
        assertEquals(SeatErrors.NO_SEAT, refusedWith(client.state(HER)));
        assertEquals(SeatErrors.NO_SEAT, refusedWith(client.run(HER, 0, "p1", "return 1", "Return one")));
        assertTrue(world.programs.runs.isEmpty());
    }

    // ---- 方法 ----

    @Test
    void stateIsHerStateWithTheGameTimeAndGeneration() throws Exception {
        get(client.open(HER));
        seats.bodyEntered(HER);
        assertEquals(new SeatClient.Sitting(1, new SeatState(world.state, null, 100, 6000)), get(client.state(HER)));
    }

    @Test
    void cutAndStopBodyReachTheWorld() throws Exception {
        get(client.open(HER));
        get(client.cut(HER, "p1", true));
        get(client.stopBody(HER));
        assertEquals(List.of("p1: true"), world.programs.cuts);
        assertEquals(List.of(HER), world.programs.bodyStops);
    }

    /** 客户端听到的程序结局。 */
    private List<ProgramResult> listenForEnds() {
        List<ProgramResult> ended = new CopyOnWriteArrayList<>();
        client.onProgramEnded((who, result) -> ended.add(result));
        return ended;
    }

    @Test
    void aProgramRunAnswersAtOnceThatItWasAcceptedAndItsStructuredOutcomeArrivesLaterWithHerStateAndTheGameTime()
            throws Exception {
        seats.bodyEntered(HER);
        get(client.open(HER));
        List<ProgramResult> ended = listenForEnds();

        assertTrue(get(client.run(HER, 1, "p1", "return 1", "Return one")).isEmpty(), "accepted: no receipt yet");
        assertEquals(List.of("p1: return 1"), world.programs.runs);
        assertEquals("Return one", world.programs.descriptions.get("p1"));
        assertTrue(ended.isEmpty(), "the program has not ended");

        world.gameTime = 250;
        world.programs.finish("p1", outcome("all done"));
        await(() -> ended.size() == 1);

        ProgramResult result = ended.get(0);
        assertEquals("p1", result.program());
        assertEquals(1, result.generation());
        assertEquals(new SeatState(world.state, null, 250, 6000), result.state());
        assertEquals(outcome("all done"), result.outcome());
        assertEquals("all done", result.outcome().message());
    }

    @Test
    void aProgramThatWasNotAcceptedAnswersItsReceiptAndNoEndComesAfterIt() throws Exception {
        get(client.open(HER));
        List<ProgramResult> ended = listenForEnds();
        world.programs.refusal = "the server is running as many programs as it allows";

        ProgramResult refused = get(client.run(HER, 0, "p1", "return 1", "Return one")).orElseThrow();

        assertTrue(refused.outcome().message().contains("as many programs as it allows"), refused.outcome().message());
        assertEquals(ScriptCall.Status.ERROR, refused.outcome().ending().status());
        assertTrue(ended.isEmpty(), "a refusal is delivered once, as the answer");
        assertTrue(events.isEmpty());
    }

    @Test
    void twoProgramsWithTheSameNameCannotRunAtOnceOnOneSeat() throws Exception {
        get(client.open(HER));
        List<ProgramResult> ended = listenForEnds();
        get(client.run(HER, 0, "p1", "return 1", "One"));
        assertEquals(com.dwinovo.numen.mcp.rpc.RpcError.INVALID_PARAMS,
                refusedWith(client.run(HER, 0, "p1", "return 2", "Two")));
        world.programs.finish("p1", outcome("one"));
        await(() -> ended.size() == 1);
        assertEquals("one", ended.get(0).outcome().message());
    }

    // ---- 代数 ----

    @Test
    void aProgramFromABrainThatBelievesAnOlderBodyIsRefusedAndNeverRun() throws Exception {
        seats.bodyEntered(HER);
        get(client.open(HER));
        seats.bodyEntered(HER);   // 她重生了:代数 2
        assertEquals(SeatErrors.STALE_GENERATION, refusedWith(client.run(HER, 1, "p1", "return 1", "One")));
        assertTrue(world.programs.runs.isEmpty(), "a program for a body that is gone was started");

        List<ProgramResult> ended = listenForEnds();
        get(client.run(HER, 2, "p2", "return 1", "One"));
        world.programs.finish("p2", outcome("fine"));
        await(() -> ended.size() == 1);
        assertEquals(2, ended.get(0).generation());
    }

    @Test
    void theErrorSaysWhichGenerationSheIsAtAndWhichYouBelieved() throws Exception {
        seats.bodyEntered(HER);
        get(client.open(HER));
        ExecutionException failed = assertThrows(ExecutionException.class, () -> get(client.run(HER, 7, "p1", "x", "X")));
        String message = ((RpcException) failed.getCause()).error().message();
        assertTrue(message.contains("generation 1") && message.contains("not 7"), message);
    }

    // ---- 事件:编号、代数、时刻 ----

    @Test
    void eventsGetIncreasingSeqsAndCarryTheGenerationAndTheTimes() throws Exception {
        seats.bodyEntered(HER);
        get(client.open(HER));
        seats.publish(HER, entry("a"));
        seats.bodyEntered(HER);
        world.gameTime = 400;
        seats.publish(HER, entry("b"));
        await(() -> events.size() == 2);

        SeatEvent first = events.get(0);
        SeatEvent second = events.get(1);
        assertEquals(List.of(1L, 2L), List.of(first.seq(), second.seq()));
        assertEquals(List.of(1L, 2L), List.of(first.entry().seq(), second.entry().seq()), "the entry carries its queue number");
        assertEquals(List.of(1L, 2L), List.of(first.generation(), second.generation()));
        assertEquals("a", first.text());
        assertEquals(100, first.gameTime());
        assertEquals(6000, first.dayTime());
        assertEquals(400, second.gameTime());
    }

    @Test
    void anEventForASeatNobodyOpenedIsKeptAndComesWithTheFirstOpen() throws Exception {
        seats.publish(HER, entry("a"));
        assertTrue(events.isEmpty());

        Opened opened = get(client.open(HER));

        assertEquals(List.of("a"), opened.queue().stream().map(SeatEvent::text).toList());
        assertTrue(events.isEmpty(), "it came in the answer, not as a second notice");
    }

    // ---- 断线 ----

    @Test
    void disconnectingCutsAProgramStartedThroughTheSeatAndItsEndIsKeptAsAnEventDeliveredOnResume() throws Exception {
        seats.bodyEntered(HER);
        get(client.open(HER));
        world.programs.onCut = stopped("this turn was cut off");
        get(client.run(HER, 1, "p1", "plugin.move.walk()", "Walk there"));

        pipe.disconnect();

        assertEquals(List.of("p1: false"), world.programs.cuts, "the program was cut, and her body left to the usual rules");
        SeatPipe second = SeatPipe.connect(seats, OWNER, Runnable::run, THREADS);
        List<SeatEvent> resumed = get(second.client().open(HER)).queue();
        assertEquals(1, resumed.size());
        SeatEvent kept = resumed.get(0);
        assertEquals("program_ended", kept.type());
        assertTrue(kept.text().contains("this turn was cut off"), kept.text());
        assertTrue(kept.text().contains("program=\"p1\"") && kept.text().contains("description=\"Walk there\""), kept.text());
        assertFalse(kept.entry().urgent(), "a program that was stopped does not wake her");
        assertEquals(stopped("this turn was cut off"), kept.outcome());
        assertEquals(1, kept.generation());
    }

    @Test
    void aProgramThatEndsOnItsOwnAfterTheConnectionDroppedIsKeptTooAndWakesHer() throws Exception {
        get(client.open(HER));
        get(client.run(HER, 0, "p1", "x", "X"));
        pipe.disconnect();   // 程序没被切断(这个世界的主机不理切断),照样跑完
        world.programs.finish("p1", outcome("ended anyway"));

        SeatPipe second = SeatPipe.connect(seats, OWNER, Runnable::run, THREADS);
        List<SeatEvent> resumed = get(second.client().open(HER)).queue();
        assertNotNull(resumed.get(0).outcome());
        assertEquals("ended anyway", resumed.get(0).outcome().message());
        assertTrue(resumed.get(0).entry().urgent(), "it ended by itself: she is woken to carry on");
    }

    @Test
    void aProgramThatEndedBeforeTheDisconnectIsNotDeliveredTwice() throws Exception {
        get(client.open(HER));
        List<ProgramResult> ended = listenForEnds();
        get(client.run(HER, 0, "p1", "x", "X"));
        world.programs.finish("p1", outcome("done"));
        await(() -> ended.size() == 1);
        pipe.disconnect();
        assertTrue(world.programs.cuts.isEmpty(), "nothing was running to cut");

        SeatPipe second = SeatPipe.connect(seats, OWNER, Runnable::run, THREADS);
        List<SeatEvent> resumed = get(second.client().open(HER)).queue();
        assertFalse(resumed.stream().anyMatch(e -> e.outcome() != null));
    }

    @Test
    void aProgramThatEndsWhileTheConnectionIsUpIsOnlyDeliveredToIt() throws Exception {
        get(client.open(HER));
        List<ProgramResult> ended = listenForEnds();
        get(client.run(HER, 0, "p1", "x", "X"));
        world.programs.finish("p1", outcome("done"));
        await(() -> ended.size() == 1);

        assertTrue(events.isEmpty(), "the end is not also an event in her queue");
        pipe.disconnect();
        SeatPipe second = SeatPipe.connect(seats, OWNER, Runnable::run, THREADS);
        assertTrue(get(second.client().open(HER)).queue().isEmpty());
    }

    // ---- 目录 ----

    @Test
    void theCatalogIsFetchedByVersionAndAChangeIsAnnouncedOnceWhenTheVersionMoves() throws Exception {
        get(client.open(HER));
        assertEquals("v1", get(client.catalog(HER)).get("version").getAsString());
        List<String> announced = new CopyOnWriteArrayList<>();
        client.onCatalogChanged((companion, version) -> announced.add(companion + "=" + version));

        Seat seat = seats.seated(HER);
        seat.catalogMayHaveChanged();
        assertTrue(announced.isEmpty(), "nothing changed, nothing announced");

        world.catalogVersion.set("v2");
        seat.catalogMayHaveChanged();
        seat.catalogMayHaveChanged();
        assertEquals(List.of(HER + "=v2"), announced);
        assertEquals("v2", get(client.catalog(HER)).get("version").getAsString());
    }

    @Test
    void theRunsTheBrainReportsAreFiredToPluginsFromThisOnePlaceInOrder() throws Exception {
        get(client.open(HER));
        List<String> heard = new java.util.concurrent.CopyOnWriteArrayList<>();
        var started = com.dwinovo.numen.api.entity.CompanionEvents.subscribe(com.dwinovo.numen.api.CompanionEvent.RUN_STARTED,
                e -> heard.add("started " + e.companion() + " " + e.runId()));
        var ended = com.dwinovo.numen.api.entity.CompanionEvents.subscribe(com.dwinovo.numen.api.CompanionEvent.RUN_ENDED,
                e -> heard.add("ended " + e.runId() + " " + e.outcome() + " " + e.reason()));
        try {
            client.runStarted(HER, 3);
            client.runEnded(HER, 3, "HALTED", "halt.owner_stop");
            client.runEnded(UUID.randomUUID(), 4, "DONE", "");   // 没坐着座位的同伴:不理

            assertEquals(List.of("started " + HER + " 3", "ended 3 HALTED halt.owner_stop"), heard);
        } finally {
            started.close();
            ended.close();
        }
    }
}
