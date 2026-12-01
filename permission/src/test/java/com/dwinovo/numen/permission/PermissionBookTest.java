package com.dwinovo.numen.permission;

import com.dwinovo.numen.api.db.Engine;
import com.dwinovo.numen.api.db.Step;
import com.dwinovo.numen.api.db.TestDb;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PermissionBookTest {

    private static final String ALICE = "alice";
    private static final String BOB = "bob";
    private static final String A1 = "a1";
    private static final String A2 = "a2";

    private static final Step NOTHING = tx -> {
    };

    private static Settings busy() {
        return Settings.FACTORY.withTier(Verb.BREAK, Tier.DENY).withTier(Verb.DROP, Tier.ALLOW)
                .withName(Verb.BREAK, "minecraft:stone").withName(Verb.BREAK, "minecraft:dirt")
                .withName(Verb.COMMAND, "say hi \"there\"\nsecond line");
    }

    private static Map<String, Map<String, Settings>> all(TestDb db) throws Exception {
        return db.read(PermissionBook::readAll);
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void replaceStoresExactlyTheGivenSettingsAndTheyComeBackAfterReopen(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, PermissionBook.schema(NOTHING))) {
            db.run(tx -> PermissionBook.replace(tx, ALICE, A1, busy()));
            assertEquals(Map.of(ALICE, Map.of(A1, busy())), all(db));
            db.reopen();
            assertEquals(Map.of(ALICE, Map.of(A1, busy())), all(db));
            assertEquals(java.util.List.of("minecraft:stone", "minecraft:dirt"), all(db).get(ALICE).get(A1).names(Verb.BREAK),
                    "名单的先后也回来");
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void replacingShrinksListsAndReturnsTiersToTheirDefault(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, PermissionBook.schema(NOTHING))) {
            db.run(tx -> PermissionBook.replace(tx, ALICE, A1, busy()));
            Settings smaller = busy().withoutName(Verb.BREAK, "minecraft:stone").withTier(Verb.BREAK, Verb.BREAK.factory())
                    .withoutName(Verb.COMMAND, "say hi \"there\"\nsecond line");
            db.run(tx -> PermissionBook.replace(tx, ALICE, A1, smaller));
            assertEquals(Map.of(ALICE, Map.of(A1, smaller)), all(db));
            assertEquals(Tier.ALLOW, all(db).get(ALICE).get(A1).tier(Verb.BREAK));
            assertEquals(java.util.List.of("minecraft:dirt"), all(db).get(ALICE).get(A1).names(Verb.BREAK));

            db.run(tx -> PermissionBook.replace(tx, ALICE, A1, Settings.FACTORY));
            assertEquals(Map.of(), all(db), "全是出厂的就一行也不留");
            assertEquals(0, (int) db.read(r -> r.queryOne("SELECT COUNT(*) AS n FROM permission_tiers", x -> x.getInt("n")).orElseThrow()));
            assertEquals(0, (int) db.read(r -> r.queryOne("SELECT COUNT(*) AS n FROM permission_names", x -> x.getInt("n")).orElseThrow()));
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void ownersAndCompanionsDoNotDisturbEachOther(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, PermissionBook.schema(NOTHING))) {
            Settings a1 = Settings.FACTORY.withTier(Verb.PLACE, Tier.ASK).withName(Verb.PLACE, "minecraft:torch");
            Settings a2 = Settings.FACTORY.withTier(Verb.ATTACK, Tier.DENY);
            Settings b1 = Settings.FACTORY.withName(Verb.PLACE, "minecraft:torch");
            db.run(tx -> {
                PermissionBook.replace(tx, ALICE, A1, a1);
                PermissionBook.replace(tx, ALICE, A2, a2);
                PermissionBook.replace(tx, BOB, A1, b1);
            });
            assertEquals(Map.of(ALICE, Map.of(A1, a1, A2, a2), BOB, Map.of(A1, b1)), all(db));

            db.run(tx -> PermissionBook.replace(tx, ALICE, A1, busy()));
            assertEquals(Map.of(ALICE, Map.of(A1, busy(), A2, a2), BOB, Map.of(A1, b1)), all(db));
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void forgetRemovesOneOwnersRowsForOneCompanionAndForgetCompanionRemovesEveryOwners(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, PermissionBook.schema(NOTHING))) {
            db.run(tx -> {
                PermissionBook.replace(tx, ALICE, A1, busy());
                PermissionBook.replace(tx, ALICE, A2, busy());
                PermissionBook.replace(tx, BOB, A1, busy());
            });
            db.run(tx -> PermissionBook.forget(tx, ALICE, A1));
            assertEquals(Map.of(ALICE, Map.of(A2, busy()), BOB, Map.of(A1, busy())), all(db));

            db.run(tx -> PermissionBook.forgetCompanion(tx, A1));
            assertEquals(Map.of(ALICE, Map.of(A2, busy())), all(db));
            assertTrue(db.read(r -> r.query("SELECT 1 AS x FROM permission_names WHERE companion = 'a1'", x -> x.getInt("x"))).isEmpty());
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void theImportStepRunsOnceRightAfterTheTablesExist(Engine engine, @TempDir Path dir) throws Exception {
        AtomicInteger runs = new AtomicInteger();
        Step imported = tx -> {
            runs.incrementAndGet();
            PermissionBook.replace(tx, ALICE, A1, busy());
        };
        try (TestDb db = new TestDb(engine, dir, PermissionBook.schema(imported))) {
            assertEquals(1, runs.get());
            assertEquals(Map.of(ALICE, Map.of(A1, busy())), all(db), "步骤看得见刚建好的表,写进去的留下");
            db.reopen();
            assertEquals(1, runs.get(), "重开不再跑");
            assertEquals(Map.of(ALICE, Map.of(A1, busy())), all(db));
        }
    }
}
