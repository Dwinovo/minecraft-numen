package com.dwinovo.numen.api.seat;

import com.dwinovo.numen.api.agent.memory.NoteBook;
import com.dwinovo.numen.api.db.Engine;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** 她的记忆在服务端:索引随 seat/open 一次交来,正文要才取,写是背景里的通知,旧文件的记忆只在她一条也没有时才收。 */
class MemorySeatTest {

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID HER = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    private static final Executor THREADS = Executors.newVirtualThreadPerTaskExecutor();

    private StubSeatWorld world;
    private Seats seats;
    private SeatClient client;

    private void wire(Engine engine) {
        world = new StubSeatWorld(engine).createdBy(HER, OWNER);
        seats = new Seats(world, THREADS);
        client = SeatPipe.connect(seats, OWNER, Runnable::run, THREADS).client();
    }

    @AfterEach
    void unplug() {
        seats.clear();
        world.close();
    }

    private static <T> T get(CompletableFuture<T> future) throws Exception {
        return future.get(10, TimeUnit.SECONDS);
    }

    private static NoteBook.Note note(String name, String content) {
        return new NoteBook.Note(name, "hook of " + name, "world", 4, content);
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void whatIsWrittenIsInTheIndexOfTheNextOpenAndTheBodyIsFetchedOnlyOnRequest(Engine engine) throws Exception {
        wire(engine);
        get(client.open(HER));

        client.putMemory(HER, note("farm", "wheat\nbeside the river"));
        client.putMemory(HER, note("mine", "iron under the hill"));
        client.forgetMemory(HER, "mine");

        Opened again = get(client.open(HER));
        assertEquals(List.of(new NoteBook.Header("farm", "hook of farm", "world", 4)), again.memory(), "the index carries no body");
        assertEquals(note("farm", "wheat\nbeside the river"), get(client.getMemory(HER, "farm")));
        assertNull(get(client.getMemory(HER, "mine")), "a forgotten one is not there");
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void clearingForgetsEverythingAndAllReturnsEveryBodyOtherwise(Engine engine) throws Exception {
        wire(engine);
        get(client.open(HER));
        client.putMemory(HER, note("b", "second"));
        client.putMemory(HER, note("a", "first"));

        assertEquals(List.of(note("a", "first"), note("b", "second")), get(client.allMemories(HER)));

        client.clearMemory(HER);
        assertEquals(List.of(), get(client.allMemories(HER)));
        assertEquals(List.of(), get(client.open(HER)).memory());
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void theOldNotesAreTakenOnlyWhileTheServerHoldsNone(Engine engine) throws Exception {
        wire(engine);
        get(client.open(HER));

        assertEquals(2, get(client.handoverMemories(HER, List.of(note("a", "1"), note("b", "2")))));
        assertEquals(2, get(client.open(HER)).memory().size());

        assertEquals(0, get(client.handoverMemories(HER, List.of(note("c", "3")))), "she already has memories: none is taken");
        assertEquals(List.of("a", "b"), get(client.open(HER)).memory().stream().map(NoteBook.Header::name).toList());
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void theMemoriesStayOnTheSameDatabaseFileAcrossARestart(Engine engine) throws Exception {
        wire(engine);
        get(client.open(HER));
        client.putMemory(HER, note("farm", "wheat"));
        get(client.open(HER));   // 排在前面的写之后
        seats.clear();
        world.restart();

        seats = new Seats(world, THREADS);
        SeatClient back = SeatPipe.connect(seats, OWNER, Runnable::run, THREADS).client();

        assertEquals(List.of("farm"), get(back.open(HER)).memory().stream().map(NoteBook.Header::name).toList());
    }
}
