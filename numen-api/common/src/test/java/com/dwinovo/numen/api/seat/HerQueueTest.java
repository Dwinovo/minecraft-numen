package com.dwinovo.numen.api.seat;

import com.dwinovo.numen.api.agent.inbox.EventQueue;
import com.dwinovo.numen.api.agent.inbox.EventTypes;
import com.dwinovo.numen.api.db.Engine;
import com.dwinovo.numen.api.db.TestDb;
import com.dwinovo.numen.api.records.QueueBook;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 她的队列在数据库里:存下的条目按规则生效、满了按规则挤、记着丢了几条的那一条也存在表里、消化掉的离开。 */
class HerQueueTest {

    private static final UUID HER = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    private static final long T0 = 1_000_000L;

    private static SeatEvent event(String type, String text, boolean urgent) {
        return SeatEvent.of(HER, 1, new EventQueue.Entry(type, text, T0, urgent), 100, 6000);
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void anEventIsStoredWithTheUrgencyTheRuleGivesAndReadsBackWithItsSeq(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, QueueBook.SCHEMA)) {
            HerQueue.Pushed overheard = db.write(tx -> HerQueue.push(tx, HER,
                    event(EventTypes.TALK, "<event kind=\"talk\">在吗</event>", true)));
            db.write(tx -> HerQueue.push(tx, HER, event(EventTypes.QUERY, "<query>喂</query>", false)));

            List<SeatEvent> queued = db.read(r -> HerQueue.snapshot(r, HER));

            assertEquals(List.of(1L, 2L), queued.stream().map(SeatEvent::seq).toList());
            assertEquals(List.of(1L, 2L), queued.stream().map(e -> e.entry().seq()).toList());
            assertEquals(List.of(false, true), queued.stream().map(e -> e.entry().urgent()).toList(),
                    "overheard talk never wakes her, the owner's words always do");
            assertEquals(queued.get(0), overheard.stored().get(0));
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void whatIsConsumedLeavesAndUnknownSeqsAreIgnored(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, QueueBook.SCHEMA)) {
            for (String text : List.of("a", "b", "c")) {
                db.write(tx -> HerQueue.push(tx, HER, event(EventTypes.TASK_FINISHED, "<event>" + text + "</event>", false)));
            }

            db.run(tx -> HerQueue.consume(tx, HER, List.of(1L, 3L, 99L)));

            assertEquals(List.of(2L), db.read(r -> HerQueue.snapshot(r, HER)).stream().map(SeatEvent::seq).toList());
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void aFullQueueDropsTheOldestAmbientAndKeepsTheCountInOneDroppedEntryThatSurvivesARestart(Engine engine, @TempDir Path dir)
            throws Exception {
        try (TestDb db = new TestDb(engine, dir, QueueBook.SCHEMA)) {
            HerQueue.Pushed last = null;
            for (int i = 0; i < EventQueue.DEFAULT_CAP + 5; i++) {
                String text = "<event>broadcast " + i + "</event>";
                last = db.write(tx -> HerQueue.push(tx, HER, event(EventTypes.SERVER_MESSAGE, text, false)));
            }

            List<SeatEvent> queued = db.read(r -> HerQueue.snapshot(r, HER));

            assertEquals(EventQueue.DEFAULT_CAP, queued.size());
            List<SeatEvent> notes = queued.stream().filter(e -> EventTypes.DROPPED.equals(e.type())).toList();
            assertEquals(1, notes.size(), "one entry says what was lost, not one per eviction");
            assertEquals(6, EventQueue.droppedCount(notes.get(0).text()));
            assertTrue(queued.stream().noneMatch(e -> e.text().contains("broadcast 0<") || e.text().contains("broadcast 5<")),
                    "the oldest went first");
            assertTrue(queued.stream().anyMatch(e -> e.text().contains("broadcast 204<")), "the newest stayed");
            assertEquals(EventTypes.DROPPED, last.stored().get(last.stored().size() - 1).type(), "the push told what it stored, the note last");
            assertFalse(last.evicted().isEmpty());

            db.reopen();

            assertEquals(6, EventQueue.droppedCount(db.read(r -> HerQueue.snapshot(r, HER)).stream()
                    .filter(e -> EventTypes.DROPPED.equals(e.type())).findFirst().orElseThrow().text()), "it survives a restart");
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void withoutAmbientTheOldestGoesWhateverItIs(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, QueueBook.SCHEMA)) {
            for (int i = 0; i <= EventQueue.DEFAULT_CAP; i++) {
                String text = "<event>job " + i + "</event>";
                db.write(tx -> HerQueue.push(tx, HER, event(EventTypes.TASK_FINISHED, text, false)));
            }

            List<SeatEvent> queued = db.read(r -> HerQueue.snapshot(r, HER));

            assertEquals(EventQueue.DEFAULT_CAP, queued.size());
            assertTrue(queued.stream().noneMatch(e -> e.seq() == 1), "the oldest was dropped");
            assertEquals(1, queued.stream().filter(e -> EventTypes.DROPPED.equals(e.type())).count());
        }
    }
}
