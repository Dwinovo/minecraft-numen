package com.dwinovo.numen.api.seat;

import com.dwinovo.numen.api.agent.inbox.EventQueue;
import com.dwinovo.numen.api.agent.inbox.EventTypes;
import com.dwinovo.numen.api.agent.llm.ConvoState;
import com.dwinovo.numen.api.agent.llm.Rows;
import com.dwinovo.numen.api.db.Engine;
import com.dwinovo.numen.mcp.rpc.RpcException;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 她的队列与记录一起:取走的条目随写进记录的行一起离开(一个事务),连接断了重连、服务器重启、换一台电脑坐上座位,队列里的事不丢也不重复。
 * 客户端与服务端经进程内的管道说话;重启是同一个库文件上新的座位表。
 */
class QueueSeatTest {

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID HER = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    private static final Executor THREADS = Executors.newVirtualThreadPerTaskExecutor();

    private StubSeatWorld world;
    private Seats seats;
    private SeatPipe pipe;

    private void wire(Engine engine) {
        world = new StubSeatWorld(engine).createdBy(HER, OWNER);
        seats = new Seats(world, THREADS);
        pipe = SeatPipe.connect(seats, OWNER, Runnable::run, THREADS);
    }

    @AfterEach
    void unplug() {
        seats.clear();
        world.close();
    }

    private static <T> T get(CompletableFuture<T> future) throws Exception {
        return future.get(10, TimeUnit.SECONDS);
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
        return new EventQueue.Entry(EventTypes.TASK_FINISHED, "<event>" + text + "</event>", 5L, false);
    }

    private static List<String> texts(List<SeatEvent> queue) {
        return queue.stream().map(SeatEvent::text).toList();
    }

    private static List<JsonObject> row(String said) {
        return new Rows.Writer("t").write(new ConvoState.Msg.User("<query>" + said + "</query>"), Rows.Stamp.NONE);
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void aReconnectGivesBackWhatWasNotConsumedPlusWhatCameWhileAwayAndNothingTwice(Engine engine) throws Exception {
        wire(engine);
        List<SeatEvent> arrived = new CopyOnWriteArrayList<>();
        pipe.client().onEvent(arrived::add);
        Opened first = get(pipe.client().open(HER));
        for (String text : List.of("a", "b", "c")) {
            seats.publish(HER, entry(text));
        }
        await(() -> arrived.size() == 3);
        // 大脑把 a 消化进了记录:这一行与 a 一起进
        pipe.client().appendRows(HER, first.conversation().conversation(), row("one"), List.of(1L));
        pipe.disconnect();
        seats.publish(HER, entry("d"));   // 没有人坐着时也存着

        SeatPipe second = SeatPipe.connect(seats, OWNER, Runnable::run, THREADS);
        Opened again = get(second.client().open(HER));

        assertEquals(List.of("<event>b</event>", "<event>c</event>", "<event>d</event>"), texts(again.queue()));
        assertEquals(List.of(2L, 3L, 4L), again.queue().stream().map(SeatEvent::seq).toList());
        assertEquals(1, again.conversation().opening().rows().size(), "the row that consumed a is in the record she reads");
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void aServerRestartKeepsTheQueueAndTheRecordOnTheSameDatabaseFile(Engine engine) throws Exception {
        wire(engine);
        Opened first = get(pipe.client().open(HER));
        seats.publish(HER, entry("a"));
        seats.publish(HER, entry("b"));
        pipe.client().appendRows(HER, first.conversation().conversation(), row("one"), List.of(1L));
        get(pipe.client().open(HER));   // 排在前面的写之后:都落了库
        seats.clear();
        world.restart();

        seats = new Seats(world, THREADS);
        SeatPipe back = SeatPipe.connect(seats, OWNER, Runnable::run, THREADS);
        Opened reopened = get(back.client().open(HER));

        assertEquals(List.of("<event>b</event>"), texts(reopened.queue()));
        assertEquals(first.conversation().conversation(), reopened.conversation().conversation());
        assertEquals(1, reopened.conversation().opening().rows().size());
        assertEquals(0, reopened.generation(), "bodies enter the world again after a restart");
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void anotherClientTakingTheSeatReadsExactlyWhatTheFirstOneLeft(Engine engine) throws Exception {
        wire(engine);
        Opened first = get(pipe.client().open(HER));
        seats.publish(HER, entry("a"));
        seats.publish(HER, entry("b"));
        pipe.client().appendRows(HER, first.conversation().conversation(), row("one"), List.of(1L));   // a 进了记录,b 还排着
        pipe.client().consume(HER, List.of(99L));   // 编号不在队里:忽略
        pipe.disconnect();   // 原来那台电脑走了

        SeatPipe other = SeatPipe.connect(seats, OWNER, Runnable::run, THREADS);   // 换一台电脑,什么也不记得
        Opened taken = get(other.client().open(HER));

        assertEquals(List.of("<event>b</event>"), texts(taken.queue()));
        assertEquals(1, taken.conversation().opening().rows().size());
        other.client().appendRows(HER, taken.conversation().conversation(), row("two"), List.of(2L));
        assertEquals(List.of(), get(other.client().open(HER)).queue(), "b went with the second row, once");
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void rowsAndTheEntriesTheyConsumedGoInOneStepAndARefusedAppendConsumesNothing(Engine engine) throws Exception {
        wire(engine);
        Opened opened = get(pipe.client().open(HER));
        seats.publish(HER, entry("a"));

        pipe.client().appendRows(HER, UUID.randomUUID(), row("wrong place"), List.of(1L));   // 不是她此刻在写的会话
        assertEquals(List.of("<event>a</event>"), texts(get(pipe.client().open(HER)).queue()), "nothing was consumed");

        pipe.client().appendRows(HER, opened.conversation().conversation(), row("right"), List.of(1L));
        Opened after = get(pipe.client().open(HER));
        assertEquals(List.of(), after.queue());
        assertEquals(1, after.conversation().opening().rows().size());
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void aClearStartsTheNewConversationAndLetsTheEntriesGoWithIt(Engine engine) throws Exception {
        wire(engine);
        get(pipe.client().open(HER));
        seats.publish(HER, entry("a"));
        UUID next = UUID.randomUUID();

        pipe.client().newConversation(HER, next, List.of(1L));

        Opened after = get(pipe.client().open(HER));
        assertEquals(next, after.conversation().conversation());
        assertEquals(List.of(), after.queue());
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void entriesThatLeaveWithoutARowAreConsumedOnTheirOwn(Engine engine) throws Exception {
        wire(engine);
        get(pipe.client().open(HER));
        seats.publish(HER, entry("a"));
        seats.publish(HER, entry("b"));

        pipe.client().consume(HER, List.of(1L));

        assertEquals(List.of("<event>b</event>"), texts(get(pipe.client().open(HER)).queue()));
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void aTransactionThatFailsLeavesTheEntriesAndTheSeatIsTakenSoTheyComeBackOnTheNextOpen(Engine engine) throws Exception {
        wire(engine);
        List<String> lost = new CopyOnWriteArrayList<>();
        pipe.client().onSeatLost((companion, reason) -> lost.add(reason));
        Opened opened = get(pipe.client().open(HER));
        seats.publish(HER, entry("a"));

        pipe.client().newConversation(HER, opened.conversation().conversation(), List.of(1L));   // 会话 id 已经有了:事务失败

        await(() -> !lost.isEmpty());
        assertEquals(List.of("write_failed"), lost);
        Opened again = get(pipe.client().open(HER));
        assertEquals(List.of("<event>a</event>"), texts(again.queue()), "the entry came back with the snapshot");
        assertEquals(opened.conversation().conversation(), again.conversation().conversation());
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void wordsPushedByTheBrainAreStoredAndComeBackLikeAnyOtherEvent(Engine engine) throws Exception {
        wire(engine);
        List<SeatEvent> arrived = new CopyOnWriteArrayList<>();
        pipe.client().onEvent(arrived::add);
        get(pipe.client().open(HER));

        List<Long> seqs = get(pipe.client().pushQueue(HER, List.of(
                new EventQueue.Entry(EventTypes.QUERY, "<query>hello</query>", 7L, false),
                new EventQueue.Entry(EventTypes.CLEAR, "clear", 8L, true))));

        assertEquals(List.of(1L, 2L), seqs);
        await(() -> arrived.size() == 2);
        assertEquals(List.of(EventTypes.QUERY, EventTypes.CLEAR), arrived.stream().map(SeatEvent::type).toList());
        assertTrue(arrived.get(0).entry().urgent(), "the rule made the owner's words urgent");
        assertFalse(arrived.get(1).entry().urgent(), "and a control command never is");
        assertEquals(2, get(pipe.client().open(HER)).queue().size(), "they are in the table, not only on the wire");
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void wordsOfAnUnregisteredKindAreRefusedAndNothingIsStored(Engine engine) throws Exception {
        wire(engine);
        get(pipe.client().open(HER));

        ExecutionException refused = assertThrows(ExecutionException.class, () -> get(pipe.client().pushQueue(HER,
                List.of(new EventQueue.Entry("no_such_kind", "x", 1L, false)))));

        assertInstanceOf(RpcException.class, refused.getCause());
        assertEquals(List.of(), get(pipe.client().open(HER)).queue());
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void whenTheQueueOverflowsTheAttachedClientIsToldWhatWentAndWhatNoteReplacedIt(Engine engine) throws Exception {
        wire(engine);
        List<Long> dropped = new CopyOnWriteArrayList<>();
        List<SeatEvent> arrived = new CopyOnWriteArrayList<>();
        pipe.client().onDropped((companion, seqs) -> dropped.addAll(seqs));
        pipe.client().onEvent(arrived::add);
        get(pipe.client().open(HER));
        for (int i = 0; i <= EventQueue.DEFAULT_CAP; i++) {
            seats.publish(HER, new EventQueue.Entry(EventTypes.SERVER_MESSAGE, "<event>broadcast " + i + "</event>", 5L, false));
        }

        await(() -> !dropped.isEmpty() && arrived.stream().anyMatch(e -> EventTypes.DROPPED.equals(e.type())));

        assertEquals(List.of(1L, 2L), dropped, "the two oldest broadcasts: one for the new one, one for the slot the note takes");
        assertEquals(EventQueue.DEFAULT_CAP, get(pipe.client().open(HER)).queue().size());
    }
}
