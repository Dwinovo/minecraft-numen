package com.dwinovo.numen.api.records;

import com.dwinovo.numen.api.db.Engine;
import com.dwinovo.numen.api.db.TestDb;
import com.dwinovo.numen.api.records.TimerBook.Owned;
import com.dwinovo.numen.api.records.TimerBook.Timer;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.file.Path;
import java.util.List;
import java.util.OptionalLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TimerBookTest {

    private static final String ALICE = "alice";
    private static final String BOB = "bob";

    private static Timer once(String id, long due) {
        return new Timer(id, due, OptionalLong.empty(), "words " + id, "her");
    }

    private static Timer repeating(String id, long due, long every) {
        return new Timer(id, due, OptionalLong.of(every), "words " + id, "owner");
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void oneShotAndRepeatingRoundTripAndPutReplaces(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, TimerBook.SCHEMA)) {
            db.run(tx -> {
                TimerBook.put(tx, ALICE, once("a", 500));
                TimerBook.put(tx, ALICE, repeating("b", 100, 24000));
            });
            assertEquals(List.of(repeating("b", 100, 24000), once("a", 500)), db.read(r -> TimerBook.timers(r, ALICE)));

            // 一次性的改成重复的、再改回来:空与非空两个方向都要换得掉
            db.run(tx -> TimerBook.put(tx, ALICE, repeating("a", 900, 20)));
            assertEquals(OptionalLong.of(20), db.read(r -> TimerBook.timers(r, ALICE)).get(1).every());
            db.run(tx -> TimerBook.put(tx, ALICE, once("a", 950)));
            assertEquals(List.of(repeating("b", 100, 24000), once("a", 950)), db.read(r -> TimerBook.timers(r, ALICE)));
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void timersAreOrderedByDueAndAllCarriesTheCompanion(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, TimerBook.SCHEMA)) {
            db.run(tx -> {
                TimerBook.put(tx, ALICE, once("late", 300));
                TimerBook.put(tx, ALICE, once("early", 100));
                TimerBook.put(tx, BOB, once("early", 50));
            });
            assertEquals(List.of("early", "late"), db.read(r -> TimerBook.timers(r, ALICE)).stream().map(Timer::id).toList());
            assertEquals(List.of(new Owned(ALICE, once("early", 100)), new Owned(ALICE, once("late", 300)),
                    new Owned(BOB, once("early", 50))), db.read(TimerBook::all));
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void removeReportsExistenceAndForgetLeavesOthersAcrossReopen(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, TimerBook.SCHEMA)) {
            db.run(tx -> {
                TimerBook.put(tx, ALICE, once("a", 1));
                TimerBook.put(tx, ALICE, once("b", 2));
                TimerBook.put(tx, BOB, once("a", 3));
            });
            assertTrue((boolean) db.write(tx -> TimerBook.remove(tx, ALICE, "a")));
            assertFalse((boolean) db.write(tx -> TimerBook.remove(tx, ALICE, "a")));
            db.reopen();
            db.run(tx -> TimerBook.forget(tx, ALICE));
            assertEquals(List.of(), db.read(r -> TimerBook.timers(r, ALICE)));
            assertEquals(List.of(once("a", 3)), db.read(r -> TimerBook.timers(r, BOB)));
        }
    }
}
