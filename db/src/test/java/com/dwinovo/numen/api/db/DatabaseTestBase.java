package com.dwinovo.numen.api.db;

import com.dwinovo.numen.api.store.StoreException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 同一份用例在每个引擎上各跑一遍:子类只给出怎么在一个目录里开那个引擎的后端。库文件在 JUnit 的临时目录里,重开是真的重开。 */
abstract class DatabaseTestBase {

    @TempDir
    Path dir;

    private final ExecutorService executor = Executors.newCachedThreadPool();
    private final List<Database> opened = new ArrayList<>();

    abstract Backend backend(Path dir);

    @AfterEach
    void closeAll() throws Exception {
        for (Database database : opened) {
            database.close().get(10, TimeUnit.SECONDS);
        }
        executor.shutdown();
    }

    Database open(Schema... schemas) throws Exception {
        Database database = Database.open(backend(dir), List.of(schemas), executor).get(10, TimeUnit.SECONDS);
        opened.add(database);
        return database;
    }

    private static Schema schema(String component, Step... steps) {
        return new Schema(component, List.of(steps));
    }

    static Schema notes(Step... extra) {
        List<Step> steps = new ArrayList<>(List.of(Step.sql(
                "CREATE TABLE notes (id BIGINT PRIMARY KEY, body VARCHAR(255))")));
        steps.addAll(Arrays.asList(extra));
        return new Schema("notes", steps);
    }

    private static Throwable failure(CompletableFuture<?> future) {
        ExecutionException e = assertThrows(ExecutionException.class, () -> future.get(10, TimeUnit.SECONDS));
        return e.getCause();
    }

    private static List<Integer> versionsOf(Database database, String component) throws Exception {
        return database.read(r -> r.query("SELECT version FROM numen_schema WHERE component = ?",
                row -> row.getInt("version"), component)).get(10, TimeUnit.SECONDS);
    }

    @Test
    void migrationsRunInOrderAndRecordTheVersion() throws Exception {
        Database database = open(notes(
                Step.sql("ALTER TABLE notes ADD COLUMN tag VARCHAR(255)"),
                tx -> tx.update("INSERT INTO notes (id, body, tag) VALUES (?, ?, ?)", 1L, "imported", "step3")));
        assertEquals(List.of(3), versionsOf(database, "notes"));
        List<String> rows = database.read(r -> r.query("SELECT body, tag FROM notes",
                row -> row.getString("body") + "/" + row.getString("tag"))).get();
        assertEquals(List.of("imported/step3"), rows);
    }

    @Test
    void droppingAColumnKeepsTheRowsAndDoesNothingWhenTheColumnIsAlreadyGone() throws Exception {
        Database database = open(notes(
                Step.sql("ALTER TABLE notes ADD COLUMN tag VARCHAR(255)"),
                tx -> tx.update("INSERT INTO notes (id, body, tag) VALUES (?, ?, ?)", 1L, "kept", "gone"),
                tx -> tx.dropColumn("notes", "tag"),
                tx -> tx.dropColumn("notes", "tag"),
                // 那一列真的没了:同名的列加得回去
                Step.sql("ALTER TABLE notes ADD COLUMN tag VARCHAR(255)")));
        List<String> rows = database.read(r -> r.query("SELECT body, tag FROM notes",
                row -> row.getString("body") + "/" + row.getString("tag"))).get();
        assertEquals(List.of("kept/null"), rows);
    }

    @Test
    void reopeningRunsOnlyTheStepsThatAreNew() throws Exception {
        List<String> ran = new ArrayList<>();
        Step first = tx -> {
            ran.add("first");
            tx.update("CREATE TABLE a (id BIGINT PRIMARY KEY)");
        };
        Step second = tx -> {
            ran.add("second");
            tx.update("CREATE TABLE b (id BIGINT PRIMARY KEY)");
        };
        open(schema("a", first)).close().get();
        Database database = open(schema("a", first, second));
        assertEquals(List.of("first", "second"), ran);
        assertEquals(List.of(2), versionsOf(database, "a"));
    }

    @Test
    void aFailingStepRollsBackAndTheOpenFails() throws Exception {
        Step seed = tx -> {
            tx.update("INSERT INTO notes (id, body) VALUES (?, ?)", 1L, "seed");
            tx.update("INSERT INTO nonexistent VALUES (1)");
        };
        Throwable cause = failure(Database.open(backend(dir), List.of(notes(seed)), executor));
        assertInstanceOf(StoreException.class, cause);
        assertTrue(cause.getMessage().contains("'notes' step 2"), cause.getMessage());

        // 第一步(建表)已提交,第二步整步回退:版本停在 1,那条种子行不在。
        Database database = open(notes());
        assertEquals(List.of(1), versionsOf(database, "notes"));
        assertEquals(List.of(), database.read(r -> r.query("SELECT id FROM notes", row -> row.getLong("id"))).get());
    }

    @Test
    void aVersionNewerThanTheCodeRefusesToOpen() throws Exception {
        open(notes(Step.sql("CREATE INDEX notes_body ON notes (body)"))).close().get();
        Throwable cause = failure(Database.open(backend(dir), List.of(notes()), executor));
        assertInstanceOf(StoreException.class, cause);
        assertTrue(cause.getMessage().contains("'notes'") && cause.getMessage().contains("newer build"), cause.getMessage());
    }

    @Test
    void duplicateComponentsAreRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> Database.open(backend(dir), List.of(notes(), notes()), executor));
    }

    @Test
    void aComponentNotPassedToOpenIsLeftAlone() throws Exception {
        open(notes(), schema("other", Step.sql("CREATE TABLE other (id BIGINT PRIMARY KEY)"))).close().get();
        Database database = open(notes());
        assertEquals(List.of(1), versionsOf(database, "other"));
    }

    @Test
    void writeCommitsAndRollbackLeavesNothing() throws Exception {
        Database database = open(notes());
        int changed = database.write(tx -> tx.update("INSERT INTO notes (id, body) VALUES (?, ?)", 1L, "kept")).get();
        assertEquals(1, changed);

        Throwable cause = failure(database.write(tx -> {
            tx.update("INSERT INTO notes (id, body) VALUES (?, ?)", 2L, "lost");
            throw new IllegalStateException("on purpose");
        }));
        assertInstanceOf(StoreException.class, cause);
        assertInstanceOf(IllegalStateException.class, cause.getCause());

        List<Long> ids = database.read(r -> r.query("SELECT id FROM notes", row -> row.getLong("id"))).get();
        assertEquals(List.of(1L), ids);
    }

    @Test
    void afterCommitRunsInOrderOnlyWhenTheTransactionCommits() throws Exception {
        Database database = open(notes());
        List<String> calls = new ArrayList<>();
        database.write(tx -> {
            tx.update("INSERT INTO notes (id, body) VALUES (?, ?)", 1L, "x");
            tx.afterCommit(() -> calls.add("one"));
            tx.afterCommit(() -> calls.add("two"));
            return null;
        }).get();
        assertEquals(List.of("one", "two"), calls);

        failure(database.write(tx -> {
            tx.afterCommit(() -> calls.add("never"));
            throw new IllegalStateException("on purpose");
        }));
        database.read(r -> null).get();
        assertEquals(List.of("one", "two"), calls);
    }

    @Test
    void anAfterCommitCallbackThatThrowsDoesNotStopTheOthers() throws Exception {
        Database database = open(notes());
        List<String> calls = new ArrayList<>();
        Throwable failed = failure(database.write(tx -> {
            tx.update("INSERT INTO notes (id, body) VALUES (?, ?)", 1L, "x");
            tx.afterCommit(() -> {
                throw new IllegalStateException("on purpose");
            });
            tx.afterCommit(() -> calls.add("still runs"));
            return null;
        }));
        assertInstanceOf(StoreException.class, failed);
        assertEquals(List.of("still runs"), calls);
        assertEquals(1, database.read(r -> r.query("SELECT id FROM notes", row -> row.getLong("id"))).get().size(),
                "the change is in the database even though a callback failed");
    }

    @Test
    void anErrorInsideTheWorkFailsTheFutureInsteadOfLeavingItPending() throws Exception {
        Database database = open(notes());
        Throwable failed = failure(database.write(tx -> {
            throw new NoClassDefFoundError("on purpose");
        }));
        assertInstanceOf(NoClassDefFoundError.class, failed);
        database.write(tx -> tx.update("INSERT INTO notes (id, body) VALUES (?, ?)", 1L, "x")).get(10, TimeUnit.SECONDS);
    }

    @Test
    void aDriverThatCannotBeLoadedFailsTheOpen() {
        Backend real = backend(dir);
        Backend broken = new Backend() {
            @Override
            public java.sql.Connection open() {
                throw new UnsatisfiedLinkError("on purpose");
            }

            @Override
            public void settle(java.sql.Connection connection) throws java.sql.SQLException {
                real.settle(connection);
            }
        };
        Throwable failed = failure(Database.open(broken, List.of(notes()), executor));
        assertInstanceOf(StoreException.class, failed);
        assertInstanceOf(UnsatisfiedLinkError.class, failed.getCause());
    }

    @Test
    void aReadSubmittedAfterAWriteSeesIt() throws Exception {
        Database database = open(notes());
        for (long id = 1; id <= 50; id++) {
            long n = id;
            database.write(tx -> tx.update("INSERT INTO notes (id, body) VALUES (?, ?)", n, "x"));
            Long count = database.read(r -> r.queryOne("SELECT COUNT(*) AS n FROM notes", row -> row.getLong("n")).orElseThrow()).get();
            assertEquals(n, count);
        }
    }

    @Test
    void writesFromManyThreadsAreSerializedAndNoneIsLost() throws Exception {
        Database database = open(notes());
        int threads = 8;
        int each = 50;
        CountDownLatch start = new CountDownLatch(1);
        List<CompletableFuture<?>> all = new ArrayList<>();
        List<Thread> submitters = new ArrayList<>();
        for (int t = 0; t < threads; t++) {
            long base = t * 1000L;
            Thread submitter = new Thread(() -> {
                try {
                    start.await();
                } catch (InterruptedException e) {
                    return;
                }
                List<CompletableFuture<?>> mine = new ArrayList<>();
                for (int i = 0; i < each; i++) {
                    long id = base + i;
                    // 读-改-写:要是两个事务能交错,计数就会丢。
                    mine.add(database.write(tx -> {
                        tx.update("INSERT INTO notes (id, body) VALUES (?, ?)", id, "x");
                        return tx.queryOne("SELECT COUNT(*) AS n FROM notes", row -> row.getLong("n")).orElseThrow();
                    }));
                }
                synchronized (all) {
                    all.addAll(mine);
                }
            });
            submitter.start();
            submitters.add(submitter);
        }
        start.countDown();
        for (Thread submitter : submitters) {
            submitter.join();
        }
        CompletableFuture.allOf(all.toArray(CompletableFuture[]::new)).get(30, TimeUnit.SECONDS);
        List<Long> seen = all.stream().map(f -> (Long) f.join()).sorted().toList();
        // 每个事务看到的行数各不相同且连续递增:是一个接一个跑的。
        for (int i = 0; i < seen.size(); i++) {
            assertEquals(i + 1L, seen.get(i));
        }
    }

    @Test
    void everySupportedTypeBindsAndReadsBack() throws Exception {
        Database database = open(schema("types", Step.sql(
                "CREATE TABLE t (id BIGINT PRIMARY KEY, s VARCHAR(255), n BIGINT, i INTEGER, flag BIGINT, b BLOB)")));
        byte[] bytes = {0, 1, 2, (byte) 255};
        database.write(tx -> {
            tx.update("INSERT INTO t (id, s, n, i, flag, b) VALUES (?, ?, ?, ?, ?, ?)",
                    1L, "héllo", Long.MAX_VALUE, 42, true, bytes);
            tx.update("INSERT INTO t (id, s, n, i, flag, b) VALUES (?, ?, ?, ?, ?, ?)",
                    2L, null, null, null, false, null);
            return null;
        }).get();

        record Full(String s, long n, int i, boolean flag, byte[] b) {}
        Full full = database.read(r -> r.queryOne("SELECT * FROM t WHERE id = 1",
                row -> new Full(row.getString("s"), row.getLong("n"), row.getInt("i"), row.getBoolean("flag"), row.getBytes("b"))))
                .get().orElseThrow();
        assertEquals("héllo", full.s());
        assertEquals(Long.MAX_VALUE, full.n());
        assertEquals(42, full.i());
        assertTrue(full.flag());
        assertArrayEquals(bytes, full.b());

        assertTrue(database.read(r -> r.queryOne("SELECT * FROM t WHERE id = 2", row -> row.isNull("s")
                && row.isNull("n") && row.isNull("i") && row.isNull("b") && !row.getBoolean("flag") && row.getString("s") == null
                && row.getBytes("b") == null)).get().orElseThrow());
        Throwable nullAsNumber = failure(database.read(r -> r.query("SELECT n FROM t WHERE id = 2", row -> row.getLong("n"))));
        assertInstanceOf(StoreException.class, nullAsNumber);

        assertEquals(Optional.empty(), database.read(r -> r.queryOne("SELECT id FROM t WHERE id = 99", row -> row.getLong("id"))).get());
        Throwable many = failure(database.read(r -> r.queryOne("SELECT id FROM t", row -> row.getLong("id"))));
        assertInstanceOf(StoreException.class, many);
    }

    @Test
    void anUnsupportedParameterTypeFailsTheWrite() throws Exception {
        Database database = open(notes());
        Throwable cause = failure(database.write(tx -> tx.update("INSERT INTO notes (id, body) VALUES (?, ?)", 1L, 2.5)));
        assertInstanceOf(IllegalArgumentException.class, cause.getCause());
    }

    @Test
    void closeDrainsPendingWorkAndLaterWorkFails() throws Exception {
        Database database = open(notes());
        CompletableFuture<Void> gate = new CompletableFuture<>();
        CompletableFuture<?> blocker = database.write(tx -> {
            gate.join();
            return null;
        });
        List<CompletableFuture<Integer>> pending = new ArrayList<>();
        for (long id = 1; id <= 20; id++) {
            long n = id;
            pending.add(database.write(tx -> tx.update("INSERT INTO notes (id, body) VALUES (?, ?)", n, "x")));
        }
        CompletableFuture<Void> closed = database.close();
        assertFalse(closed.isDone());
        gate.complete(null);
        closed.get(10, TimeUnit.SECONDS);
        assertTrue(blocker.isDone());
        assertTrue(pending.stream().allMatch(f -> f.isDone() && !f.isCompletedExceptionally()));
        assertInstanceOf(StoreException.class, failure(database.write(tx -> 1)));
    }

    @Test
    void idleIsFalseWhileWorkIsRunningOrQueuedAndTrueOnceItIsDone() throws Exception {
        Database database = open(notes());
        awaitIdle(database);
        CompletableFuture<Void> gate = new CompletableFuture<>();
        CompletableFuture<?> running = database.write(tx -> {
            gate.join();
            return null;
        });
        CompletableFuture<?> queued = database.read(r -> 1);
        assertFalse(database.idle());
        gate.complete(null);
        running.get(10, TimeUnit.SECONDS);
        queued.get(10, TimeUnit.SECONDS);
        awaitIdle(database);
    }

    /** future 在车道上的任务里完成,车道晚一点才记为空闲,所以等一下。 */
    private static void awaitIdle(Database database) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!database.idle()) {
            assertTrue(System.nanoTime() < deadline, "the lane never went idle");
            Thread.sleep(1);
        }
    }

    @Test
    void dataSurvivesCloseAndReopen() throws Exception {
        Database first = open(notes());
        first.write(tx -> tx.update("INSERT INTO notes (id, body) VALUES (?, ?)", 7L, "kept")).get();
        first.settle().get();
        first.close().get();

        Database second = open(notes());
        List<String> bodies = second.read(r -> r.query("SELECT body FROM notes WHERE id = ?", row -> row.getString("body"), 7L)).get();
        assertEquals(List.of("kept"), bodies);
    }
}
