package com.dwinovo.numen.api.records;

import com.dwinovo.numen.api.db.Engine;
import com.dwinovo.numen.api.db.TestDb;
import com.dwinovo.numen.api.db.Schema;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** 四本账登记在同一个库里:各记各的版本,重开不重跑步骤(步骤本身也写成能重跑)。 */
class SchemasTest {

    private static final List<Schema> ALL = List.of(
            StreamBook.schema(tx -> { }), MemoryBook.SCHEMA, QueueBook.SCHEMA, TimerBook.schema(tx -> { }));

    private static final Map<String, Integer> EXPECTED = Map.of("stream", 3, "memory", 1, "queue", 1, "timers", 2);

    @ParameterizedTest
    @EnumSource(Engine.class)
    void everyBookRecordsItsOwnVersionAndReopeningKeepsData(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, ALL.toArray(Schema[]::new))) {
            assertEquals(EXPECTED, versions(db));
            db.write(tx -> QueueBook.push(tx, "alice", "t", "kept"));
            db.reopen();
            assertEquals(EXPECTED, versions(db));
            assertEquals(1, db.read(r -> QueueBook.all(r, "alice")).size());
        }
    }

    private static Map<String, Integer> versions(TestDb db) throws Exception {
        Map<String, Integer> out = new TreeMap<>();
        db.read(r -> r.query("SELECT component, version FROM numen_schema",
                row -> out.put(row.getString("component"), row.getInt("version"))));
        return out;
    }
}
