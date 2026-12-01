package com.dwinovo.numen.api.db;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** SQLite 上的全套用例。 */
class SqliteDatabaseTest extends DatabaseTestBase {

    @Override
    Backend backend(Path dir) {
        return Engine.SQLITE.backend(dir);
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
