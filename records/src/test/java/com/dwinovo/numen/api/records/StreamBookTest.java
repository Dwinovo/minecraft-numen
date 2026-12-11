package com.dwinovo.numen.api.records;

import com.dwinovo.numen.api.db.Engine;
import com.dwinovo.numen.api.db.TestDb;
import com.dwinovo.numen.api.records.StreamBook.NewRow;
import com.dwinovo.numen.api.records.StreamBook.Row;
import com.dwinovo.numen.api.records.StreamBook.SessionInfo;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static com.dwinovo.numen.api.db.TestDb.assertFailsWith;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

class StreamBookTest {

    private static final String ALICE = "alice";
    private static final String BOB = "bob";

    private static NewRow row(int n) {
        return new NewRow(1000 + n, "assistant", null, "body " + n);
    }

    private static List<NewRow> rows(int count) {
        List<NewRow> out = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            out.add(row(i));
        }
        return out;
    }

    private static List<Long> seqs(List<Row> rows) {
        return rows.stream().map(Row::seq).toList();
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void seqIsContiguousFromOneAndAppendsContinueTheCounting(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, StreamBook.schema(tx -> { }))) {
            db.run(tx -> StreamBook.begin(tx, ALICE, "s1", 1));
            assertEquals(0L, (long) db.read(r -> StreamBook.lastSeq(r, "s1")));
            assertEquals(1L, (long) db.write(tx -> StreamBook.append(tx, "s1", rows(3))));
            assertEquals(4L, (long) db.write(tx -> StreamBook.append(tx, "s1", rows(2))));
            assertEquals(5L, (long) db.read(r -> StreamBook.lastSeq(r, "s1")));
            List<Row> all = db.read(r -> StreamBook.from(r, "s1", 1, 100));
            assertEquals(List.of(1L, 2L, 3L, 4L, 5L), seqs(all));
            assertEquals(new Row(1, 1001, "assistant", null, "body 1"), all.get(0));
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void sessionsAreIndependentAndCurrentFollowsTheLatestBegin(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, StreamBook.schema(tx -> { }))) {
            assertEquals(Optional.empty(), db.read(r -> StreamBook.current(r, ALICE)));
            db.run(tx -> StreamBook.begin(tx, ALICE, "s1", 10));
            db.write(tx -> StreamBook.append(tx, "s1", rows(2)));
            db.run(tx -> StreamBook.begin(tx, ALICE, "s2", 20));
            assertEquals(Optional.of("s2"), db.read(r -> StreamBook.current(r, ALICE)));
            assertEquals(1L, (long) db.write(tx -> StreamBook.append(tx, "s2", rows(1))));
            assertEquals(List.of(new SessionInfo("s1", 10), new SessionInfo("s2", 20)),
                    db.read(r -> StreamBook.sessions(r, ALICE)));
            assertEquals(2L, (long) db.read(r -> StreamBook.lastSeq(r, "s1")));
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void misuseIsRejectedAndLeavesNothingBehind(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, StreamBook.schema(tx -> { }))) {
            db.run(tx -> StreamBook.begin(tx, ALICE, "s1", 1));
            assertFailsWith(IllegalArgumentException.class, () -> db.run(tx -> StreamBook.begin(tx, BOB, "s1", 2)));
            assertFailsWith(IllegalArgumentException.class, () -> db.write(tx -> StreamBook.append(tx, "nope", rows(1))));
            assertFailsWith(IllegalArgumentException.class, () -> db.write(tx -> StreamBook.append(tx, "s1", List.of())));
            assertEquals(Optional.empty(), db.read(r -> StreamBook.current(r, BOB)));
            assertEquals(0L, (long) db.read(r -> StreamBook.lastSeq(r, "s1")));
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void rangeAndPagingHonourLimitsAndEnds(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, StreamBook.schema(tx -> { }))) {
            db.run(tx -> StreamBook.begin(tx, ALICE, "s1", 1));
            db.write(tx -> StreamBook.append(tx, "s1", rows(10)));
            assertEquals(List.of(4L, 5L, 6L), seqs(db.read(r -> StreamBook.from(r, "s1", 4, 3))));
            assertEquals(List.of(9L, 10L), seqs(db.read(r -> StreamBook.from(r, "s1", 9, 50))));
            assertEquals(List.of(), seqs(db.read(r -> StreamBook.from(r, "s1", 11, 5))));
            assertEquals(List.of(), seqs(db.read(r -> StreamBook.from(r, "s1", 1, 0))));
            // 往回翻页:不含 beforeSeq 本身,返回升序
            assertEquals(List.of(7L, 8L, 9L), seqs(db.read(r -> StreamBook.before(r, "s1", 10, 3))));
            assertEquals(List.of(1L, 2L), seqs(db.read(r -> StreamBook.before(r, "s1", 3, 50))));
            assertEquals(List.of(), seqs(db.read(r -> StreamBook.before(r, "s1", 1, 5))));
            assertEquals(List.of(8L, 9L, 10L), seqs(db.read(r -> StreamBook.before(r, "s1", 999, 3))));
            assertFailsWith(IllegalArgumentException.class, () -> db.read(r -> StreamBook.from(r, "s1", 1, -1)));
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void marksFindTheRowsTheyWereGivenTo(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, StreamBook.schema(tx -> { }))) {
            db.run(tx -> StreamBook.begin(tx, ALICE, "s1", 1));
            db.run(tx -> StreamBook.begin(tx, ALICE, "s2", 2));
            db.write(tx -> StreamBook.append(tx, "s1", List.of(
                    row(1), new NewRow(5, "summary", "boundary", "a"), row(3),
                    new NewRow(7, "summary", "boundary", "b"), new NewRow(8, "note", "other", "c"))));
            db.write(tx -> StreamBook.append(tx, "s2", List.of(new NewRow(9, "summary", "boundary", "elsewhere"))));
            assertEquals(4L, db.read(r -> StreamBook.lastMarked(r, "s1", "boundary")).orElseThrow().seq());
            assertEquals(List.of(2L, 4L), seqs(db.read(r -> StreamBook.marked(r, "s1", "boundary", 1))));
            assertEquals(List.of(4L), seqs(db.read(r -> StreamBook.marked(r, "s1", "boundary", 3))));
            assertEquals(List.of(), seqs(db.read(r -> StreamBook.marked(r, "s1", "boundary", 5))));
            assertEquals(Optional.empty(), db.read(r -> StreamBook.lastMarked(r, "s1", "absent")));
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void aPictureIsStoredAndReadBackWithItsSession(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, StreamBook.schema(tx -> { }))) {
            db.run(tx -> StreamBook.begin(tx, ALICE, "s1", 1));
            byte[] bytes = {0, 1, 2, (byte) 255, (byte) 0xD8};
            db.run(tx -> StreamBook.putPicture(tx, "s1", "p1", "image/jpeg", bytes, 5));
            db.reopen();
            StreamBook.Picture read = db.read(r -> StreamBook.picture(r, "p1")).orElseThrow();
            assertEquals("s1", read.session());
            assertEquals("image/jpeg", read.media());
            assertArrayEquals(bytes, read.data());
            assertEquals(Optional.empty(), db.read(r -> StreamBook.picture(r, "nope")));
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void aPictureNeedsAnExistingSessionAndANewId(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, StreamBook.schema(tx -> { }))) {
            db.run(tx -> StreamBook.begin(tx, ALICE, "s1", 1));
            db.run(tx -> StreamBook.begin(tx, BOB, "s2", 1));
            db.run(tx -> StreamBook.putPicture(tx, "s1", "p1", "image/jpeg", new byte[] {1}, 5));
            assertFailsWith(IllegalArgumentException.class,
                    () -> db.run(tx -> StreamBook.putPicture(tx, "nope", "p2", "image/jpeg", new byte[] {2}, 5)));
            assertFailsWith(IllegalArgumentException.class,
                    () -> db.run(tx -> StreamBook.putPicture(tx, "s2", "p1", "image/jpeg", new byte[] {3}, 5)));
            assertEquals(Optional.empty(), db.read(r -> StreamBook.picture(r, "p2")));
            assertArrayEquals(new byte[] {1}, db.read(r -> StreamBook.picture(r, "p1")).orElseThrow().data());
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void forgetTakesTheCompanionsPicturesAndLeavesOthers(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, StreamBook.schema(tx -> { }))) {
            db.run(tx -> StreamBook.begin(tx, ALICE, "a1", 1));
            db.run(tx -> StreamBook.begin(tx, ALICE, "a2", 2));
            db.run(tx -> StreamBook.begin(tx, BOB, "b1", 3));
            db.run(tx -> StreamBook.putPicture(tx, "a1", "pa1", "image/jpeg", new byte[] {1}, 5));
            db.run(tx -> StreamBook.putPicture(tx, "a2", "pa2", "image/jpeg", new byte[] {2}, 5));
            db.run(tx -> StreamBook.putPicture(tx, "b1", "pb1", "image/jpeg", new byte[] {3}, 5));

            db.run(tx -> StreamBook.forget(tx, ALICE));
            assertEquals(Optional.empty(), db.read(r -> StreamBook.picture(r, "pa1")));
            assertEquals(Optional.empty(), db.read(r -> StreamBook.picture(r, "pa2")));
            assertEquals("b1", db.read(r -> StreamBook.picture(r, "pb1")).orElseThrow().session());
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void forgetRemovesOnlyThatCompanionAndDataSurvivesReopen(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, StreamBook.schema(tx -> { }))) {
            db.run(tx -> StreamBook.begin(tx, ALICE, "a1", 1));
            db.run(tx -> StreamBook.begin(tx, BOB, "b1", 2));
            db.write(tx -> StreamBook.append(tx, "a1", rows(3)));
            db.write(tx -> StreamBook.append(tx, "b1", rows(2)));
            db.reopen();
            assertEquals(3L, (long) db.read(r -> StreamBook.lastSeq(r, "a1")));
            assertEquals(Optional.of("b1"), db.read(r -> StreamBook.current(r, BOB)));

            db.run(tx -> StreamBook.forget(tx, ALICE));
            assertEquals(Optional.empty(), db.read(r -> StreamBook.current(r, ALICE)));
            assertEquals(List.of(), db.read(r -> StreamBook.sessions(r, ALICE)));
            assertEquals(0L, (long) db.read(r -> StreamBook.lastSeq(r, "a1")));
            assertEquals(2L, (long) db.read(r -> StreamBook.lastSeq(r, "b1")));
            assertEquals(List.of(new SessionInfo("b1", 2)), db.read(r -> StreamBook.sessions(r, BOB)));
        }
    }
}
