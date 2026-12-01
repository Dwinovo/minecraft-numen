package com.dwinovo.numen.api.records;

import com.dwinovo.numen.api.db.Database;
import com.dwinovo.numen.api.db.Engine;
import com.dwinovo.numen.api.db.Reads;
import com.dwinovo.numen.api.db.Schema;
import com.dwinovo.numen.api.db.Tx;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** 测试用的一个真库:在给定引擎与目录里开,{@link #reopen} 是真的关掉再开(同一个库文件)。 */
final class TestDb implements AutoCloseable {

    private final Engine engine;
    private final Path dir;
    private final Schema[] schemas;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    private Database database;

    TestDb(Engine engine, Path dir, Schema... schemas) throws Exception {
        this.engine = engine;
        this.dir = dir;
        this.schemas = schemas;
        open();
    }

    private void open() throws Exception {
        database = Database.open(engine.backend(dir), List.of(schemas), executor).get(10, TimeUnit.SECONDS);
    }

    void reopen() throws Exception {
        database.close().get(10, TimeUnit.SECONDS);
        open();
    }

    <T> T write(Function<Tx, T> work) throws Exception {
        return database.write(work).get(10, TimeUnit.SECONDS);
    }

    void run(Consumer<Tx> work) throws Exception {
        write(tx -> {
            work.accept(tx);
            return null;
        });
    }

    <T> T read(Function<Reads, T> work) throws Exception {
        return database.read(work).get(10, TimeUnit.SECONDS);
    }

    /** 车道上的失败包在 ExecutionException 里;原因链里要有预期的那个异常。 */
    static void assertFailsWith(Class<? extends Throwable> expected, ThrowingRunnable action) {
        Throwable cause = assertThrows(ExecutionException.class, action::run);
        while (cause != null && !expected.isInstance(cause)) {
            cause = cause.getCause();
        }
        assertNotNull(cause, "expected " + expected.getSimpleName() + " in the cause chain");
    }

    @FunctionalInterface
    interface ThrowingRunnable {
        void run() throws Exception;
    }

    @Override
    public void close() throws Exception {
        database.close().get(10, TimeUnit.SECONDS);
        executor.shutdown();
    }
}
