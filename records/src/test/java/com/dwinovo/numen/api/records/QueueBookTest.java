package com.dwinovo.numen.api.records;

import com.dwinovo.numen.api.db.Engine;
import com.dwinovo.numen.api.db.TestDb;
import com.dwinovo.numen.api.records.QueueBook.Entry;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

class QueueBookTest {

    private static final String ALICE = "alice";
    private static final String BOB = "bob";

    private static List<Long> seqs(List<Entry> entries) {
        return entries.stream().map(Entry::seq).toList();
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void seqIsPerCompanionAndStartsAtOne(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, QueueBook.SCHEMA)) {
            assertEquals(1L, (long) db.write(tx -> QueueBook.push(tx, ALICE, "chat", "a")));
            assertEquals(2L, (long) db.write(tx -> QueueBook.push(tx, ALICE, "chat", "b")));
            assertEquals(1L, (long) db.write(tx -> QueueBook.push(tx, BOB, "chat", "c")));
            assertEquals(List.of(new Entry(1, "chat", "a"), new Entry(2, "chat", "b")), db.read(r -> QueueBook.all(r, ALICE)));
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void seqIsNeverReusedAfterRemovalNorAfterReopen(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, QueueBook.SCHEMA)) {
            db.write(tx -> QueueBook.push(tx, ALICE, "t", "1"));
            db.write(tx -> QueueBook.push(tx, ALICE, "t", "2"));
            db.write(tx -> QueueBook.push(tx, ALICE, "t", "3"));
            // 删掉最大的:现有条目的最大值回到 2,但下一个编号仍是 4
            assertEquals(1, (int) db.write(tx -> QueueBook.remove(tx, ALICE, Set.of(3L))));
            assertEquals(4L, (long) db.write(tx -> QueueBook.push(tx, ALICE, "t", "4")));
            // 队列清空之后也一样
            assertEquals(3, (int) db.write(tx -> QueueBook.remove(tx, ALICE, Set.of(1L, 2L, 4L))));
            assertEquals(List.of(), db.read(r -> QueueBook.all(r, ALICE)));
            db.reopen();
            assertEquals(5L, (long) db.write(tx -> QueueBook.push(tx, ALICE, "t", "5")));
            assertEquals(List.of(5L), seqs(db.read(r -> QueueBook.all(r, ALICE))));
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void afterReturnsOnlyWhatCameLaterAndRemoveCountsWhatWasThere(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, QueueBook.SCHEMA)) {
            for (int i = 1; i <= 5; i++) {
                String body = "b" + i;
                db.write(tx -> QueueBook.push(tx, ALICE, "t", body));
            }
            assertEquals(List.of(4L, 5L), seqs(db.read(r -> QueueBook.after(r, ALICE, 3))));
            assertEquals(List.of(), seqs(db.read(r -> QueueBook.after(r, ALICE, 5))));
            assertEquals(List.of(1L, 2L, 3L, 4L, 5L), seqs(db.read(r -> QueueBook.after(r, ALICE, 0))));
            assertEquals(2, (int) db.write(tx -> QueueBook.remove(tx, ALICE, Set.of(2L, 4L, 99L))));
            assertEquals(0, (int) db.write(tx -> QueueBook.remove(tx, BOB, Set.of(1L))));
            assertEquals(List.of(1L, 3L, 5L), seqs(db.read(r -> QueueBook.all(r, ALICE))));
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void forgetDropsTheCompanionAndHerCounterOnly(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, QueueBook.SCHEMA)) {
            db.write(tx -> QueueBook.push(tx, ALICE, "t", "a"));
            db.write(tx -> QueueBook.push(tx, ALICE, "t", "b"));
            db.write(tx -> QueueBook.push(tx, BOB, "t", "c"));
            db.run(tx -> QueueBook.forget(tx, ALICE));
            assertEquals(List.of(), db.read(r -> QueueBook.all(r, ALICE)));
            assertEquals(List.of(new Entry(1, "t", "c")), db.read(r -> QueueBook.all(r, BOB)));
            assertEquals(1L, (long) db.write(tx -> QueueBook.push(tx, ALICE, "t", "again")));
        }
    }
}
