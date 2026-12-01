package com.dwinovo.numen.api.database;

import com.dwinovo.numen.api.db.Engine;
import com.dwinovo.numen.api.db.TestDb;
import com.dwinovo.numen.api.records.MemoryBook;
import com.dwinovo.numen.api.records.QueueBook;
import com.dwinovo.numen.api.records.RosterBook;
import com.dwinovo.numen.api.records.StreamBook;
import com.dwinovo.numen.api.records.TimerBook;
import com.dwinovo.numen.permission.PermissionBook;
import com.dwinovo.numen.permission.Settings;
import com.dwinovo.numen.permission.Tier;
import com.dwinovo.numen.permission.Verb;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** 遣散她,她在库里每一本账里的行都没了,别的同伴的一行不动。 */
class ForgettingTest {

    private static final UUID HER = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    private static final UUID OTHER = UUID.fromString("00000000-0000-0000-0000-0000000000c2");
    private static final String OWNER = "00000000-0000-0000-0000-00000000000a";

    /** 她在这些表里各有几行:名册、记录(会话、行、当前指针)、记忆、队列(条目、计数)、定时、设置(档位、名单)。 */
    private static final List<String> TABLES = List.of("roster_entries", "stream_sessions", "stream_current", "memory_entries", "queue_entries",
            "queue_counters", "timer_entries", "permission_tiers", "permission_names");

    private static void fill(TestDb db, UUID companion) throws Exception {
        String who = companion.toString();
        String session = UUID.randomUUID().toString();
        db.run(tx -> {
            RosterBook.put(tx, new RosterBook.Row(who, OWNER, "她", "minecraft:overworld", 1, 2, 3, "", "", "", "", "",
                    Optional.empty(), "", OptionalLong.empty()));
            StreamBook.begin(tx, who, session, 1);
            StreamBook.append(tx, session, List.of(new StreamBook.NewRow(1, "user", null, "{}")));
            MemoryBook.put(tx, who, new MemoryBook.Memory("farm", "hook", "world", 1, "wheat"), 1);
            QueueBook.push(tx, who, "talk", "{}");
            TimerBook.put(tx, who, new TimerBook.Timer("tm1", 10, java.util.OptionalLong.empty(), "看炉子", "her"));
            TimerBook.put(tx, who, new TimerBook.Timer("a1b2c3d4", 20, java.util.OptionalLong.of(1000), "巡逻", "owner"));
            PermissionBook.replace(tx, OWNER, who, Settings.FACTORY.withTier(Verb.BREAK, Tier.DENY).withName(Verb.COMMAND, "msg"));
        });
    }

    private static int rows(TestDb db, String table, UUID companion) throws Exception {
        return db.read(r -> r.queryOne("SELECT COUNT(*) AS n FROM " + table + " WHERE companion = ?", row -> row.getInt("n"),
                companion.toString()).orElseThrow());
    }

    private static int sessionRows(TestDb db, UUID companion) throws Exception {
        return db.read(r -> r.queryOne("SELECT COUNT(*) AS n FROM stream_rows WHERE session IN "
                + "(SELECT id FROM stream_sessions WHERE companion = ?)", row -> row.getInt("n"), companion.toString()).orElseThrow());
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void noRowOfHersIsLeftInAnyBookAndTheOthersAreUntouched(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, RosterBook.schema(tx -> { }), StreamBook.schema(tx -> { }), MemoryBook.SCHEMA, QueueBook.SCHEMA,
                TimerBook.schema(tx -> { }), PermissionBook.schema(tx -> { }))) {
            db.run(tx -> RosterBook.setWorldId(tx, "w-1"));
            fill(db, HER);
            fill(db, OTHER);
            for (String table : TABLES) {
                assertEquals(true, rows(db, table, HER) > 0, "the fixture put something of hers in " + table);
            }

            db.run(tx -> Forgetting.companion(tx, HER));

            for (String table : TABLES) {
                assertEquals(0, rows(db, table, HER), table);
                assertEquals(true, rows(db, table, OTHER) > 0, "the other companion keeps her rows in " + table);
            }
            assertEquals(Optional.of("w-1"), db.read(RosterBook::worldId), "the world's identity is not hers");
            assertEquals(0, sessionRows(db, HER));
            assertEquals(1, sessionRows(db, OTHER));
        }
    }
}
