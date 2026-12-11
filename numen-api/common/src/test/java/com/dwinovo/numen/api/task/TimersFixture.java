package com.dwinovo.numen.api.task;

import com.dwinovo.numen.api.db.Database;
import com.dwinovo.numen.api.db.Engine;
import com.dwinovo.numen.api.records.TimerBook;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** 测试用的一个真库加其上读进内存的 {@link Timers}:{@code dir} 里的库文件,账的导入步骤是空的;{@link #reopen} 是真的关掉再开同一个文件。 */
final class TimersFixture implements AutoCloseable {

    private final Engine engine;
    private final Path dir;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    private Database database;
    private Timers timers;

    TimersFixture(Engine engine, Path dir) throws Exception {
        this.engine = engine;
        this.dir = dir;
        open();
    }

    private void open() throws Exception {
        database = Database.open(engine.backend(dir), List.of(TimerBook.schema(tx -> { })), executor).get(10, TimeUnit.SECONDS);
        timers = Timers.load(database);
    }

    Database database() {
        return database;
    }

    /** 此刻内存里的定时。 */
    Timers timers() {
        return timers;
    }

    /** 车道上已交的写都落下去。 */
    void settle() throws Exception {
        database.read(reads -> null).get(10, TimeUnit.SECONDS);
    }

    /** 库关掉、在同一个文件上再开,定时从库里重新读:服务器重启。 */
    void reopen() throws Exception {
        database.close().get(10, TimeUnit.SECONDS);
        open();
    }

    @Override
    public void close() throws Exception {
        database.close().get(10, TimeUnit.SECONDS);
        executor.shutdown();
    }
}
