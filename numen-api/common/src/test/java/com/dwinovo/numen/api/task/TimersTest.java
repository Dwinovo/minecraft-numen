package com.dwinovo.numen.api.task;

import com.dwinovo.numen.api.db.Engine;
import com.dwinovo.numen.api.records.TimerBook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 她给自己定的提醒与她的主人给她定的日程。
 *
 * <p>提醒有三件事这里必须钉死:到点按<b>游戏刻</b>算(世界不跑表就不走)、到点时刻是<b>绝对</b>的(重启不重新计时)、
 * 编号不重(模型手上那个编号还认得)。日程多一件:只有座位上有人坐才响,错过几个间隔都合成一次,从响的那一刻起算下次。
 */
class TimersTest {

    private static final UUID SHE = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID OTHER = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final long HOUR = Schedule.MIN_EVERY_TICKS;

    /** 记下到点的事怎么办的:谁的座位上有人坐、谁的身体在世界里、谁的提醒还得等。 */
    private static final class Recorder implements Timers.Hands {
        final Set<UUID> seated = new HashSet<>();
        /** 身体在世界里的才发得出提醒;不在的留着等(或已被遣散,见 {@link #gone})。 */
        final Set<UUID> inWorld = new HashSet<>();
        final List<String> reminded = new ArrayList<>();
        final List<Schedule> said = new ArrayList<>();

        @Override
        public boolean remind(UUID companion, TimerBook.Timer reminder) {
            if (!inWorld.contains(companion)) {
                return false;
            }
            reminded.add(reminder.id());
            return true;
        }

        @Override
        public boolean seated(UUID companion) {
            return seated.contains(companion);
        }

        @Override
        public void say(UUID companion, Schedule schedule) {
            said.add(schedule);
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void aReminderComesDueOnlyAfterItsDelayInGameTicks(Engine engine, @TempDir Path dir) throws Exception {
        try (TimersFixture fixture = new TimersFixture(engine, dir)) {
            Timers timers = fixture.timers();
            Recorder hands = new Recorder();
            hands.inWorld.add(SHE);
            TimerBook.Timer t = timers.set(SHE, 1_000L, 30, "回来收炉子里的铁");

            timers.sweep(1_599L, hands);
            assertTrue(hands.reminded.isEmpty(), "差一刻就不算到");
            assertEquals(30L, Timers.remainingSeconds(t, 1_000L));
            assertEquals(0L, Timers.remainingSeconds(t, 9_999L));

            timers.sweep(1_620L, hands);
            assertEquals(List.of(t.id()), hands.reminded);
            assertTrue(timers.list(SHE).isEmpty(), "响过的提醒摘掉");
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void aReminderWhoseBodyIsNotInTheWorldWaitsForHer(Engine engine, @TempDir Path dir) throws Exception {
        try (TimersFixture fixture = new TimersFixture(engine, dir)) {
            Timers timers = fixture.timers();
            Recorder hands = new Recorder();
            TimerBook.Timer t = timers.set(SHE, 0L, 1, "等她回来");

            timers.sweep(100L, hands);
            assertEquals(List.of(t), timers.list(SHE), "她不在世界里,表留着");

            hands.inWorld.add(SHE);
            timers.sweep(200L, hands);
            assertEquals(List.of(t.id()), hands.reminded, "她回来之后的第一次扫描响,晚响不会响错");
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void aRestartDoesNotPutTheTimerBackToTheStart(Engine engine, @TempDir Path dir) throws Exception {
        // 存的是绝对到点刻。存成"还剩多少秒"的话,重启一次就白等一次。
        try (TimersFixture fixture = new TimersFixture(engine, dir)) {
            fixture.timers().set(SHE, 1_000L, 60, "看看小麦熟了没");
            fixture.settle();

            fixture.reopen();

            // 世界跑到 1900 刻(已过 45 秒),剩下的该是 15 秒,不是重新的 60 秒
            assertEquals(15L, Timers.remainingSeconds(fixture.timers().list(SHE).getFirst(), 1_900L));
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void idsAreTmAndSixHexDigitsForRemindersAndEightHexDigitsForSchedulesAndNeverRepeatWithinACompanion(Engine engine,
                                                                                                          @TempDir Path dir) throws Exception {
        try (TimersFixture fixture = new TimersFixture(engine, dir)) {
            Timers timers = fixture.timers();
            Set<String> seen = new HashSet<>();
            for (int round = 0; round < 50; round++) {
                TimerBook.Timer reminder = timers.set(SHE, 0L, 10, "一");
                assertTrue(reminder.id().matches("tm[0-9a-f]{6}"), reminder.id());
                assertTrue(seen.add(reminder.id()), "no repeat: " + reminder.id());
                timers.cancel(SHE, reminder.id());
                Schedule schedule = timers.putSchedule(SHE, null, "二", HOUR, 0L);
                assertTrue(schedule.id().matches("[0-9a-f]{8}"), schedule.id());
                assertTrue(seen.add(schedule.id()), "no repeat: " + schedule.id());
                timers.deleteSchedule(SHE, schedule.id());
            }
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void aReminderCanOnlyBeCancelledByTheCompanionThatSetItAndNotAScheduleByThatId(Engine engine, @TempDir Path dir) throws Exception {
        try (TimersFixture fixture = new TimersFixture(engine, dir)) {
            Timers timers = fixture.timers();
            TimerBook.Timer t = timers.set(SHE, 0L, 10, "回来看炉子");
            Schedule owners = timers.putSchedule(SHE, null, "巡逻", HOUR, 0L);

            assertFalse(timers.cancel(OTHER, t.id()));
            assertFalse(timers.cancel(SHE, owners.id()), "她撤不掉主人定的日程");
            assertTrue(timers.cancel(SHE, t.id()));
            assertTrue(timers.list(SHE).isEmpty());
            assertEquals(List.of(owners), timers.schedules(SHE));
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void aFullBoardRefusesInsteadOfGrowingAndSchedulesDoNotCountAgainstIt(Engine engine, @TempDir Path dir) throws Exception {
        try (TimersFixture fixture = new TimersFixture(engine, dir)) {
            Timers timers = fixture.timers();
            for (int i = 0; i < Timers.MAX_PER_COMPANION; i++) {
                assertNotNull(timers.set(SHE, 0L, i + 1, "第 " + i + " 个"));
            }
            assertNull(timers.set(SHE, 0L, 60, "多出来的这个"));
            // 上限是每只同伴的,不是全服的
            assertNotNull(timers.set(OTHER, 0L, 60, "别人的表"));
            assertNotNull(timers.putSchedule(SHE, null, "主人的日程", HOUR, 0L), "日程的条数另算");
        }
    }

    @Test
    void outOfRangeDelaysAreClampedNotRejected() {
        // 夹住并在回执里说明,比失败强:失败要浪费模型一整轮
        assertEquals(Timers.MIN_SECONDS, Timers.clampSeconds(0));
        assertEquals(Timers.MIN_SECONDS, Timers.clampSeconds(-5));
        assertEquals(Timers.MAX_SECONDS, Timers.clampSeconds(999_999));
        assertEquals(60, Timers.clampSeconds(60));
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void theListIsOrderedByWhichFiresFirst(Engine engine, @TempDir Path dir) throws Exception {
        try (TimersFixture fixture = new TimersFixture(engine, dir)) {
            fixture.timers().set(SHE, 0L, 600, "晚的");
            fixture.timers().set(SHE, 0L, 30, "早的");

            assertEquals("早的", fixture.timers().list(SHE).getFirst().words());
        }
    }

    // ---- 主人的日程 ----

    @ParameterizedTest
    @EnumSource(Engine.class)
    void aScheduleSpeaksOnlyWhileSomeoneSitsAndThenWaitsAFullIntervalFromTheFiring(Engine engine, @TempDir Path dir) throws Exception {
        try (TimersFixture fixture = new TimersFixture(engine, dir)) {
            Timers timers = fixture.timers();
            Recorder hands = new Recorder();
            Schedule made = timers.putSchedule(SHE, null, "看看炉子", 2 * HOUR, 100);
            assertEquals(100 + 2 * HOUR, made.due(), "从存的那一刻起算");

            timers.sweep(100 + 2 * HOUR + 5, hands);
            assertEquals(List.of(), hands.said, "座位上没人:不响");

            hands.seated.add(SHE);
            timers.sweep(100 + 2 * HOUR + 40, hands);
            assertEquals(List.of(made.words()), hands.said.stream().map(Schedule::words).toList(), "有人坐之后的第一次扫描响一次");
            assertEquals(100 + 2 * HOUR + 40 + 2 * HOUR, timers.schedules(SHE).getFirst().due(), "下次从响的那一刻起算");

            timers.sweep(100 + 2 * HOUR + 80, hands);
            assertEquals(1, hands.said.size(), "同一个间隔里不响第二次");
            timers.sweep(100 + 4 * HOUR + 80, hands);
            assertEquals(2, hands.said.size());
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void manyMissedIntervalsAreOneFiringAndTheNextOneIsNotMadeUp(Engine engine, @TempDir Path dir) throws Exception {
        try (TimersFixture fixture = new TimersFixture(engine, dir)) {
            Timers timers = fixture.timers();
            Recorder hands = new Recorder();
            timers.putSchedule(SHE, null, "巡逻", HOUR, 0);

            hands.seated.add(SHE);
            timers.sweep(5 * HOUR + 500, hands);
            assertEquals(1, hands.said.size(), "five intervals missed, one delivery");

            timers.sweep(6 * HOUR + 400, hands);
            assertEquals(1, hands.said.size());
            timers.sweep(6 * HOUR + 520, hands);
            assertEquals(2, hands.said.size());
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void aFiringIsInTheDatabaseSoARestartDoesNotResendIt(Engine engine, @TempDir Path dir) throws Exception {
        try (TimersFixture fixture = new TimersFixture(engine, dir)) {
            Recorder hands = new Recorder();
            hands.seated.add(SHE);
            fixture.timers().putSchedule(SHE, null, "喂鸡", HOUR, 0);
            fixture.timers().sweep(HOUR, hands);
            assertEquals(1, hands.said.size());
            fixture.settle();

            fixture.reopen();
            fixture.timers().sweep(HOUR + 20, hands);

            assertEquals(1, hands.said.size());
            assertEquals(2 * HOUR, fixture.timers().schedules(SHE).getFirst().due());
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void editingRestartsTheTimingAndKeepsTheIdAndTheOthersAreUntouched(Engine engine, @TempDir Path dir) throws Exception {
        try (TimersFixture fixture = new TimersFixture(engine, dir)) {
            Timers timers = fixture.timers();
            Schedule one = timers.putSchedule(SHE, null, "一", HOUR, 0);
            Schedule two = timers.putSchedule(SHE, null, "二", 3 * HOUR, 0);

            Schedule edited = timers.putSchedule(SHE, one.id(), "  改过的  ", 5 * HOUR, 700);

            assertEquals(new Schedule(one.id(), "改过的", 5 * HOUR, 700 + 5 * HOUR), edited);
            assertEquals(List.of(two, edited), timers.schedules(SHE));
            assertEquals(List.of(), timers.schedules(OTHER), "别的同伴没有");
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void refusalsKeepTheLimitsAndMessagesOfTheOldSchedules(Engine engine, @TempDir Path dir) throws Exception {
        try (TimersFixture fixture = new TimersFixture(engine, dir)) {
            Timers timers = fixture.timers();
            assertEquals("a schedule needs words to say",
                    assertThrows(IllegalArgumentException.class, () -> timers.putSchedule(SHE, null, "  ", HOUR, 0)).getMessage());
            assertEquals("a schedule needs words to say",
                    assertThrows(IllegalArgumentException.class, () -> timers.putSchedule(SHE, null, null, HOUR, 0)).getMessage());
            assertEquals("a schedule's words are at most 500 characters", assertThrows(IllegalArgumentException.class,
                    () -> timers.putSchedule(SHE, null, "长".repeat(Schedule.MAX_TEXT + 1), HOUR, 0)).getMessage());
            assertEquals("a schedule repeats every 1000 to 2400000 ticks", assertThrows(IllegalArgumentException.class,
                    () -> timers.putSchedule(SHE, null, "太快", HOUR - 1, 0)).getMessage());
            assertThrows(IllegalArgumentException.class, () -> timers.putSchedule(SHE, null, "太慢", Schedule.MAX_EVERY_TICKS + 1, 0));
            assertEquals("no such schedule", assertThrows(IllegalArgumentException.class,
                    () -> timers.putSchedule(SHE, "00000000", "改谁", HOUR, 0)).getMessage());
            assertEquals(List.of(), timers.schedules(SHE), "refused ones leave nothing behind");

            for (int i = 0; i < Schedule.MAX; i++) {
                timers.putSchedule(SHE, null, "第 " + i + " 条", HOUR, 0);
            }
            assertEquals("at most 8 schedules per companion",
                    assertThrows(IllegalArgumentException.class, () -> timers.putSchedule(SHE, null, "多出来的", HOUR, 0)).getMessage());
            timers.putSchedule(OTHER, null, "别的同伴的上限另算", HOUR, 0);
            assertFalse(timers.deleteSchedule(SHE, "00000000"));
            assertTrue(timers.deleteSchedule(SHE, timers.schedules(SHE).getFirst().id()));
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void oldSchedulesAreTakenOnlyWhileTheOwnerHasNoneAndKeepTheirIdsAndDueTimes(Engine engine, @TempDir Path dir) throws Exception {
        try (TimersFixture fixture = new TimersFixture(engine, dir)) {
            Timers timers = fixture.timers();
            Schedule kept = new Schedule("1a2b3c4d", "旧的话", 2 * HOUR, 7_000);
            Schedule broken = new Schedule("ffffffff", "太快", 5, 9_000);

            assertEquals(1, timers.handOver(SHE, List.of(kept, broken)), "过不了校验的丢掉");
            assertEquals(List.of(kept), timers.schedules(SHE));

            assertEquals(0, timers.handOver(SHE, List.of(new Schedule("0badf00d", "另一条", HOUR, 1))), "已经有了:一条不收");
            assertEquals(List.of(kept), timers.schedules(SHE));
            fixture.settle();

            fixture.reopen();
            assertEquals(List.of(kept), fixture.timers().schedules(SHE));
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void bothKindsSurviveARestartAndForgettingHerDropsThemFromMemory(Engine engine, @TempDir Path dir) throws Exception {
        try (TimersFixture fixture = new TimersFixture(engine, dir)) {
            TimerBook.Timer reminder = fixture.timers().set(SHE, 10L, 60, "提醒");
            Schedule schedule = fixture.timers().putSchedule(SHE, null, "日程", HOUR, 10L);
            fixture.settle();

            fixture.reopen();

            assertEquals(List.of(reminder), fixture.timers().list(SHE));
            assertEquals(List.of(schedule), fixture.timers().schedules(SHE));
            assertEquals(Timers.BY_OWNER, fixture.database().read(r -> TimerBook.timers(r, SHE.toString())).get().stream()
                    .filter(t -> t.id().equals(schedule.id())).findFirst().orElseThrow().setBy());

            fixture.timers().forget(SHE);
            assertEquals(List.of(), fixture.timers().list(SHE));
            assertEquals(List.of(), fixture.timers().schedules(SHE));
        }
    }
}
