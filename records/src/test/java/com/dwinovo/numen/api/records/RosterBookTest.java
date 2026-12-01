package com.dwinovo.numen.api.records;

import com.dwinovo.numen.api.db.Engine;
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
        return new Row(companion, "owner-1", name, "minecraft:overworld", 1, -2, 3, "", "", "", "", "",
                Optional.empty(), "", OptionalLong.empty());
    }

    /** 每一列都带值的一行,换掉与读回时一列都不能丢。 */
    private static Row full(String companion) {
        return new Row(companion, "owner-2", "小焰", "minecraft:the_nether", -100, 64, 2_000_000, "textures-value", "textures-sig",
                "skin:blue", "minecraft.mine.dig", "minecraft.mine.dig({x = 1})", Optional.of("server"), "cheating at cards",
                OptionalLong.of(4200));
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
