package com.dwinovo.numen.plugins.minecraft.gametest;

import com.dwinovo.numen.api.db.Database;
import com.dwinovo.numen.api.db.Schema;
import com.dwinovo.numen.api.db.Step;
import com.dwinovo.numen.api.db.sqlite.SqliteBackend;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.storage.LevelResource;

/** 世界数据库的后端:在真正的模组环境里,服务端的模组代码经 {@link Database} 与内嵌的 SQLite 在世界文件夹里开库、写、读、收口。 */
public class DatabaseDriverGameTests {

    /**
     * 在世界文件夹里开一个库:迁移建表、写入、读回,设置是我们给的(WAL、外键),收口后日志并回了主文件;
     * 原生库解压在我们给的目录里,不在系统临时目录。
     */
    @GameTest(template = "floor16", timeoutTicks = 100, batch = "numen_db")
    public static void the_embedded_sqlite_opens_a_world_file_writes_reads_and_settles(GameTestHelper helper) throws Exception {
        var server = helper.getLevel().getServer();
        Path file = server.getWorldPath(LevelResource.ROOT).resolve("numen-driver-gametest.db");
        Path nativeDir = server.getServerDirectory().resolve("numen-native");
        for (String suffix : new String[] {"", "-wal", "-shm"}) {
            Files.deleteIfExists(Path.of(file + suffix));
        }
        Schema notes = new Schema("gametest_notes", List.of(Step.sql(
                "CREATE TABLE note (id TEXT PRIMARY KEY, body TEXT NOT NULL)")));

        ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
        try {
            Database database = Database.open(new SqliteBackend(file, nativeDir), List.of(notes), executor).get(10, TimeUnit.SECONDS);
            database.write(tx -> tx.update("INSERT INTO note VALUES (?, ?)", "a", "她在这个世界里的数据")).get(10, TimeUnit.SECONDS);
            List<String> bodies = database.read(r -> r.query("SELECT body FROM note WHERE id = ?",
                    row -> row.getString("body"), "a")).get(10, TimeUnit.SECONDS);
            helper.assertTrue(bodies.equals(List.of("她在这个世界里的数据")), "the row did not read back: " + bodies);
            List<String> journal = database.read(r -> r.query("PRAGMA journal_mode", row -> row.getString("journal_mode")))
                    .get(10, TimeUnit.SECONDS);
            helper.assertTrue(journal.equals(List.of("wal")), "journal_mode is " + journal);
            List<Integer> foreignKeys = database.read(r -> r.query("PRAGMA foreign_keys", row -> row.getInt("foreign_keys")))
                    .get(10, TimeUnit.SECONDS);
            helper.assertTrue(foreignKeys.equals(List.of(1)), "foreign_keys is " + foreignKeys);
            database.settle().get(10, TimeUnit.SECONDS);
            helper.assertTrue(Files.size(Path.of(file + "-wal")) == 0, "the log is not empty after settle");
            helper.assertTrue(Files.size(file) > 0, "the main file is empty after settle");
            database.close().get(10, TimeUnit.SECONDS);
        } finally {
            executor.shutdown();
        }
        try (var extracted = Files.list(nativeDir)) {
            helper.assertTrue(extracted.anyMatch(p -> p.getFileName().toString().startsWith("sqlite-")),
                    "the native library was not extracted under " + nativeDir);
        }
        helper.succeed();
    }
}
