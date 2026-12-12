package com.dwinovo.numen.api.db.sqlite;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SqliteBackendTest {

    /** 装进来的原生库在进程退出前一直被占着(Windows 上删不掉),所以解压目录放构建目录里,不放会被清理的临时目录。 */
    private static final Path NATIVE_DIR = Path.of("build", "sqlite-native-test").toAbsolutePath();

    @TempDir
    Path dir;

    @Test
    void opensWithOurSettingsWritesReadsAndSettles() throws Exception {
        Path file = dir.resolve("world.db");
        SqliteBackend backend = new SqliteBackend(file, NATIVE_DIR);
        try (Connection db = backend.open()) {
            assertEquals("wal", pragma(db, "journal_mode"));
            assertEquals("1", pragma(db, "synchronous"));
            assertEquals("5000", pragma(db, "busy_timeout"));
            assertEquals("1", pragma(db, "foreign_keys"));
            try (Statement s = db.createStatement()) {
                s.execute("CREATE TABLE note (id TEXT PRIMARY KEY, body TEXT NOT NULL)");
                s.execute("INSERT INTO note VALUES ('a', 'hello')");
                try (ResultSet rows = s.executeQuery("SELECT body FROM note WHERE id = 'a'")) {
                    assertTrue(rows.next());
                    assertEquals("hello", rows.getString(1));
                }
            }
            backend.settle(db);
            assertEquals(0, Files.size(Path.of(file + "-wal")), "the log is empty after settle");
            assertTrue(Files.size(file) > 0);
        }
        try (var extracted = Files.list(NATIVE_DIR)) {
            assertTrue(extracted.anyMatch(p -> p.getFileName().toString().startsWith("sqlite-")),
                    "the native library was extracted under the directory we gave");
        }
    }

    private static String pragma(Connection db, String name) throws Exception {
        try (Statement s = db.createStatement(); ResultSet rows = s.executeQuery("PRAGMA " + name)) {
            rows.next();
            return rows.getString(1);
        }
    }
}
