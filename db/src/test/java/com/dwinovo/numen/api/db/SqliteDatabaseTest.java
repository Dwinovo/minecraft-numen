package com.dwinovo.numen.api.db;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** SQLite 上的全套用例;这个后端就是 0012 里"默认 SQLite"那一份的样子:预写日志、开外键,存盘时把日志并回主文件。 */
class SqliteDatabaseTest extends DatabaseTestBase {

    @Override
    Backend backend(Path dir) {
        return new Backend() {
            @Override
            public Connection open() throws SQLException {
                Connection connection = DriverManager.getConnection("jdbc:sqlite:" + dir.resolve("test.db"));
                try (Statement statement = connection.createStatement()) {
                    statement.execute("PRAGMA journal_mode = WAL");
                    statement.execute("PRAGMA foreign_keys = ON");
                }
                return connection;
            }

            @Override
            public void settle(Connection connection) throws SQLException {
                try (Statement statement = connection.createStatement()) {
                    statement.execute("PRAGMA wal_checkpoint(TRUNCATE)");
                }
            }
        };
    }

    @Test
    void settleFoldsTheWriteAheadLogIntoTheMainFile() throws Exception {
        Database database = open(notes());
        database.write(tx -> tx.update("INSERT INTO notes (id, body) VALUES (?, ?)", 1L, "x")).get();
        Path wal = dir.resolve("test.db-wal");
        assertTrue(Files.size(wal) > 0);
        database.settle().get();
        assertEquals(0, Files.size(wal));
    }
}
