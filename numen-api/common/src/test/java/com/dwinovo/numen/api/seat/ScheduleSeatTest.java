package com.dwinovo.numen.api.seat;

import com.dwinovo.numen.api.db.Engine;
import com.dwinovo.numen.api.task.Schedule;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 她的主人的日程经座位管:{@code seat/open} 带着现有的,存与删在服务端校验、答复里是存下的那一条或办不成的原因,旧文件的日程只在服务端一条也没有时才收。 */
class ScheduleSeatTest {

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID HER = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    private static final Executor THREADS = Executors.newVirtualThreadPerTaskExecutor();
    private static final long HOUR = Schedule.MIN_EVERY_TICKS;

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

    @ParameterizedTest
    @EnumSource(Engine.class)
    void aStoredScheduleIsTheAnswerAndIsInTheNextOpenWithTheTimeCountedFromTheServersClock(Engine engine) throws Exception {
        wire(engine);
        assertEquals(List.of(), get(client.open(HER)).schedules());

        SeatClient.SchedulePut put = get(client.putSchedule(HER, null, "  看看炉子 ", 2 * HOUR));
        Schedule stored = put.stored();
        assertNull(put.refused());
        assertEquals(new Schedule(stored.id(), "看看炉子", 2 * HOUR, world.gameTime + 2 * HOUR), stored);

        assertEquals(List.of(stored), get(client.open(HER)).schedules());

        SeatClient.SchedulePut edited = get(client.putSchedule(HER, stored.id(), "喂鸡", 3 * HOUR));
        assertEquals(stored.id(), edited.stored().id());
        assertEquals(List.of(edited.stored()), get(client.open(HER)).schedules());
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void aRefusalComesBackWithItsReasonAndStoresNothing(Engine engine) throws Exception {
        wire(engine);
        get(client.open(HER));

        assertEquals("a schedule needs words to say", get(client.putSchedule(HER, null, " ", HOUR)).refused());
        assertEquals("a schedule repeats every 1000 to 2400000 ticks", get(client.putSchedule(HER, null, "太快", 1)).refused());
        assertEquals("no such schedule", get(client.putSchedule(HER, "00000000", "改谁", HOUR)).refused());
        for (int i = 0; i < Schedule.MAX; i++) {
            assertNull(get(client.putSchedule(HER, null, "第 " + i + " 条", HOUR)).refused());
        }
        assertEquals("at most 8 schedules per companion", get(client.putSchedule(HER, null, "多出来的", HOUR)).refused());
        assertEquals(Schedule.MAX, get(client.open(HER)).schedules().size());
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void deletingAnswersWhetherItExistedAndItIsGoneFromTheNextOpen(Engine engine) throws Exception {
        wire(engine);
        get(client.open(HER));
        String id = get(client.putSchedule(HER, null, "巡逻", HOUR)).stored().id();

        assertTrue(get(client.deleteSchedule(HER, id)));
        assertFalse(get(client.deleteSchedule(HER, id)));
        assertEquals(List.of(), get(client.open(HER)).schedules());
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void onlyTheConnectionSittingInHerSeatMayManageHerSchedules(Engine engine) {
        wire(engine);   // 没有 seat/open:这条连接没有坐她的座位

        assertThrows(ExecutionException.class, () -> get(client.putSchedule(HER, null, "巡逻", HOUR)));
        assertThrows(ExecutionException.class, () -> get(client.deleteSchedule(HER, "00000000")));
        assertEquals(List.of(), world.timers().schedules(HER));
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void theOldSchedulesAreTakenOnlyWhileTheServerHoldsNoneOfTheOwnersAndTheAnswerIsTheWholeList(Engine engine) throws Exception {
        wire(engine);
        get(client.open(HER));
        Schedule old = new Schedule("1a2b3c4d", "旧的话", 2 * HOUR, 7_000);

        SeatClient.ScheduleHandover first = get(client.handoverSchedules(HER, List.of(old)));
        assertEquals(1, first.taken());
        assertEquals(List.of(old), first.schedules());

        SeatClient.ScheduleHandover second = get(client.handoverSchedules(HER, List.of(new Schedule("0badf00d", "另一条", HOUR, 1))));
        assertEquals(0, second.taken());
        assertEquals(List.of(old), second.schedules());
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void theSchedulesStayOnTheSameDatabaseFileAcrossARestart(Engine engine) throws Exception {
        wire(engine);
        get(client.open(HER));
        Schedule stored = get(client.putSchedule(HER, null, "巡逻", HOUR)).stored();
        get(client.open(HER));   // 排在前面的写之后
        seats.clear();
        world.restart();

        seats = new Seats(world, THREADS);
        SeatClient back = SeatPipe.connect(seats, OWNER, Runnable::run, THREADS).client();

        assertEquals(List.of(stored), get(back.open(HER)).schedules());
    }
}
