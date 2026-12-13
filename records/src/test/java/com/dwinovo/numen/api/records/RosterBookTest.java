package com.dwinovo.numen.api.records;

import com.dwinovo.numen.api.db.Engine;
import com.dwinovo.numen.api.db.Schema;
import com.dwinovo.numen.api.db.Step;
import com.dwinovo.numen.api.db.TestDb;
import com.dwinovo.numen.api.records.RosterBook.Row;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RosterBookTest {

    private static Row idle(String companion, String name) {
        return new Row(companion, "owner-1", name, "minecraft:overworld", 1, -2, 3, "", "", "",
                Optional.empty(), "", OptionalLong.empty());
    }

    /** 每一列都带值的一行,换掉与读回时一列都不能丢。 */
    private static Row full(String companion) {
        return new Row(companion, "owner-2", "小焰", "minecraft:the_nether", -100, 64, 2_000_000, "textures-value", "textures-sig",
                "skin:blue", Optional.of("server"), "cheating at cards", OptionalLong.of(4200));
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void everyColumnRoundTripsAndPutReplacesTheWholeRow(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, RosterBook.schema(tx -> { }))) {
            db.run(tx -> {
                RosterBook.put(tx, idle("b", "阿岩"));
                RosterBook.put(tx, full("a"));
            });
            assertEquals(List.of(full("a"), idle("b", "阿岩")), db.read(RosterBook::all));

            // 空与非空两个方向都要换得掉
            db.run(tx -> RosterBook.put(tx, idle("a", "小焰")));
            db.run(tx -> RosterBook.put(tx, full("b")));
            assertEquals(List.of(idle("a", "小焰"), full("b")), db.read(RosterBook::all));
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void chosenOptionsAreKeptPerCompanionAndGoWithTheRow(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, RosterBook.schema(tx -> { }))) {
            db.run(tx -> {
                RosterBook.put(tx, idle("a", "一"));
                RosterBook.put(tx, idle("b", "二"));
                RosterBook.setOption(tx, "a", "minecraft.hostile_mobs", "flee");
                RosterBook.setOption(tx, "a", "minecraft.hostile_mobs", "nothing");
                RosterBook.setOption(tx, "a", "other.thing", "x");
                RosterBook.setOption(tx, "b", "minecraft.hostile_mobs", "fight");
            });
            assertEquals(java.util.Map.of("a", java.util.Map.of("minecraft.hostile_mobs", "nothing", "other.thing", "x"),
                    "b", java.util.Map.of("minecraft.hostile_mobs", "fight")), db.read(RosterBook::options));

            db.run(tx -> RosterBook.remove(tx, "a"));
            assertEquals(java.util.Map.of("b", java.util.Map.of("minecraft.hostile_mobs", "fight")),
                    db.read(RosterBook::options), "遣散她,她选的设置一并没了");
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void removeReportsExistenceAndOnlyHitsThatCompanion(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, RosterBook.schema(tx -> { }))) {
            db.run(tx -> {
                RosterBook.put(tx, idle("a", "一"));
                RosterBook.put(tx, idle("b", "二"));
            });
            assertTrue((boolean) db.write(tx -> RosterBook.remove(tx, "a")));
            assertFalse((boolean) db.write(tx -> RosterBook.remove(tx, "a")));
            db.reopen();
            assertEquals(List.of(idle("b", "二")), db.read(RosterBook::all));
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void theWorldIdentityIsOneValueThatSurvivesReopeningAndIsReplaceable(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, RosterBook.schema(tx -> { }))) {
            assertEquals(Optional.empty(), db.read(RosterBook::worldId));
            db.run(tx -> RosterBook.setWorldId(tx, "w-1"));
            db.reopen();
            assertEquals(Optional.of("w-1"), db.read(RosterBook::worldId));
            db.run(tx -> RosterBook.setWorldId(tx, "w-2"));
            assertEquals(Optional.of("w-2"), db.read(RosterBook::worldId));
            assertEquals(List.of(), db.read(RosterBook::all), "the identity is not a companion");
        }
    }

    /** 已经发出去的库:名册表带着"手上的活"两列,走到了第 2 步。打开后那两列没了,行还在,照常能写。 */
    @ParameterizedTest
    @EnumSource(Engine.class)
    void aRosterThatStillHasTheTaskColumnsKeepsItsRowsWhenOpened(Engine engine, @TempDir Path dir) throws Exception {
        Schema shipped = new Schema(RosterBook.COMPONENT, List.of(Step.sql(
                "CREATE TABLE IF NOT EXISTS roster_entries ("
                        + "companion VARCHAR(64) NOT NULL PRIMARY KEY, owner VARCHAR(64) NOT NULL, name VARCHAR(255) NOT NULL, "
                        + "dimension VARCHAR(255) NOT NULL, x INT NOT NULL, y INT NOT NULL, z INT NOT NULL, "
                        + "skin_value TEXT NOT NULL, skin_sig TEXT NOT NULL, skin_ref TEXT NOT NULL, "
                        + "task_name TEXT NOT NULL, task_lua TEXT NOT NULL, "
                        + "outside_why VARCHAR(16), outside_reason TEXT NOT NULL, left_at BIGINT)",
                "CREATE TABLE IF NOT EXISTS roster_world ("
                        + "slot VARCHAR(16) NOT NULL PRIMARY KEY, world_id VARCHAR(64) NOT NULL)"),
                tx -> { }));
        try (TestDb db = new TestDb(engine, dir, shipped)) {
            db.run(tx -> tx.update("INSERT INTO roster_entries (companion, owner, name, dimension, x, y, z, skin_value, skin_sig, "
                    + "skin_ref, task_name, task_lua, outside_why, outside_reason, left_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    "a", "owner-2", "小焰", "minecraft:the_nether", -100, 64, 2_000_000, "textures-value", "textures-sig",
                    "skin:blue", "minecraft.move.follow", "minecraft.move.follow(nil)", "server", "cheating at cards", 4200L));
        }
        AtomicInteger imports = new AtomicInteger();
        try (TestDb db = new TestDb(engine, dir, RosterBook.schema(tx -> imports.incrementAndGet()))) {
            assertEquals(0, imports.get(), "the import already ran in this database");
            assertEquals(List.of(full("a")), db.read(RosterBook::all));
            db.run(tx -> RosterBook.put(tx, idle("b", "阿岩")));
            db.reopen();
            assertEquals(List.of(full("a"), idle("b", "阿岩")), db.read(RosterBook::all));
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void theImportSlotRunsOnceOnTheFreshTablesAndNotAgainAfterReopening(Engine engine, @TempDir Path dir) throws Exception {
        AtomicInteger runs = new AtomicInteger();
        try (TestDb db = new TestDb(engine, dir, RosterBook.schema(tx -> {
            runs.incrementAndGet();
            RosterBook.put(tx, idle("old", "旧"));
            RosterBook.setWorldId(tx, "old-world");
        }))) {
            assertEquals(1, runs.get());
            assertEquals(List.of(idle("old", "旧")), db.read(RosterBook::all));
            assertEquals(Optional.of("old-world"), db.read(RosterBook::worldId));
            db.reopen();
            assertEquals(1, runs.get());
        }
    }
}
