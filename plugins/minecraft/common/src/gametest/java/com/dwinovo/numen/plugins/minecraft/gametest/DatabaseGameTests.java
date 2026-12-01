package com.dwinovo.numen.plugins.minecraft.gametest;

import com.dwinovo.numen.api.database.WorldDatabase;
import com.dwinovo.numen.api.db.Database;
import com.dwinovo.numen.api.home.Homes;
import com.dwinovo.numen.api.records.QueueBook;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;

import java.nio.file.Files;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;

import static com.dwinovo.numen.plugins.minecraft.gametest.GameTestKit.steps;

/** 世界的数据库:测试服务器启动时开的那一个,经一本账写、读,存盘收口之后文件在世界的 Numen 目录里。 */
public class DatabaseGameTests {

    /** 写一条队列条目再读回、收口、清掉;每一步都是等 future 完成,不在服务器线程上阻塞。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_db")
    public static void the_world_database_is_open_and_serves_writes_reads_and_settles(GameTestHelper helper) {
        var server = helper.getLevel().getServer();
        Database database = WorldDatabase.of(server);
        String companion = "gametest-" + UUID.randomUUID();
        AtomicReference<CompletableFuture<List<QueueBook.Entry>>> read = new AtomicReference<>();
        AtomicReference<CompletableFuture<Void>> settled = new AtomicReference<>();
        AtomicReference<CompletableFuture<Void>> cleaned = new AtomicReference<>();

        steps(helper)
                .thenExecute(() -> read.set(database
                        .write(tx -> QueueBook.push(tx, companion, "gametest", "hello"))
                        .thenCompose(seq -> database.read(r -> QueueBook.after(r, companion, 0)))))
                .thenWaitUntil(() -> {
                    helper.assertTrue(read.get().isDone(), "the write and read have not finished");
                    List<QueueBook.Entry> entries = read.get().join();
                    helper.assertTrue(entries.equals(List.of(new QueueBook.Entry(1, "gametest", "hello"))),
                            "the entry did not read back: " + entries);
                })
                .thenExecute(() -> settled.set(database.settle()))
                .thenWaitUntil(() -> {
                    helper.assertTrue(settled.get().isDone(), "settle has not finished");
                    settled.get().join();
                    helper.assertTrue(Files.isRegularFile(Homes.of(server).world().resolve("numen.db")),
                            "numen.db is not in the world's Numen directory");
                })
                .thenExecute(() -> cleaned.set(database.write(tx -> {
                    QueueBook.forget(tx, companion);
                    return null;
                })))
                .thenWaitUntil(() -> {
                    helper.assertTrue(cleaned.get().isDone(), "the clean-up has not finished");
                    cleaned.get().join();
                })
                .thenSucceed();
    }
}
