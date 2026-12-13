package com.dwinovo.numen.api.entity;

import com.dwinovo.numen.api.db.Engine;
import com.dwinovo.numen.api.db.TestDb;
import com.dwinovo.numen.api.database.Forgetting;
import com.dwinovo.numen.api.records.MemoryBook;
import com.dwinovo.numen.api.records.QueueBook;
import com.dwinovo.numen.api.records.RosterBook;
import com.dwinovo.numen.api.records.StreamBook;
import com.dwinovo.numen.api.records.TimerBook;
import com.dwinovo.numen.api.social.Social;
import com.dwinovo.numen.permission.PermissionBook;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 名册是"谁存在"的唯一权威。它在库里,所以每个会改它的操作都要连库关了再开之后还在:内存里换掉的值与排进写车道的改动是同一份。
 */
class CompanionRegistryTest {

    private static final UUID OWNER = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
    private static final UUID OTHER_OWNER = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");
    private static final UUID A = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID B = UUID.fromString("22222222-2222-2222-2222-222222222222");

    private static CompanionRegistry.Entry entry(String name, UUID owner) {
        return new CompanionRegistry.Entry(name, owner, Level.OVERWORLD, new BlockPos(1, 2, 3));
    }

    private static TestDb open(Engine engine, Path dir) throws Exception {
        return new TestDb(engine, dir, RosterBook.schema(tx -> { }));
    }

    /** 关库(等写车道排空)再开,读回来的名册:证明落进了库。 */
    private static CompanionRegistry reloaded(TestDb db) throws Exception {
        db.reopen();
        return CompanionRegistry.load(db.database());
    }

    // ---- 落库 ----

    @ParameterizedTest
    @EnumSource(Engine.class)
    void entriesSurviveAClosedAndReopenedDatabase(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = open(engine, dir)) {
            CompanionRegistry reg = CompanionRegistry.load(db.database());
            reg.put(A, entry("小焰", OWNER));
            reg.put(B, entry("阿岩", OTHER_OWNER).withSkin("val", "sig", "skin:blue"));

            CompanionRegistry back = reloaded(db);

            assertEquals("小焰", back.find(A).name());
            assertEquals(OWNER, back.find(A).owner());
            assertEquals(Level.OVERWORLD, back.find(A).dimension());
            assertEquals(new BlockPos(1, 2, 3), back.find(A).pos());
            assertEquals("val", back.find(B).skinValue(), "皮肤不能在重开时丢");
            assertEquals("sig", back.find(B).skinSig());
            assertEquals("skin:blue", back.find(B).skinRef());
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void beingRemovedFromTheServerSurvivesUntilTheOwnerSummonsHerAgain(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = open(engine, dir)) {
            CompanionRegistry reg = CompanionRegistry.load(db.database());
            reg.put(A, entry("小焰", OWNER));
            reg.markOutside(A, Attendance.Outside.byServer("cheating at cards"));

            CompanionRegistry back = reloaded(db);
            assertTrue(back.find(A).outside().server(), "被请出去必须活过重开——否则主人一上线就把她悄悄重建了");
            assertEquals("cheating at cards", back.find(A).removedFor());

            back.markReturned(A);
            assertFalse(reloaded(db).find(A).outside().isOutside());
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void anOwnerOrderedOfflineSurvivesAndIsNotAServerRemoval(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = open(engine, dir)) {
            CompanionRegistry reg = CompanionRegistry.load(db.database());
            reg.put(A, entry("小焰", OWNER));
            reg.markOutside(A, Attendance.Outside.byOwner());
            reg.markLeftAt(A, 4200L);

            CompanionRegistry back = reloaded(db);

            assertEquals(Attendance.Why.OWNER, back.find(A).outside().why());
            assertEquals(4200L, back.find(A).leftAt());
            assertEquals("", back.find(A).removedFor(), "主人让她下线的,面板的名册不当作被请出了服务器");
            back.markReturned(A);
            back.markLeftAt(A, -1L);
            CompanionRegistry cleared = reloaded(db);
            assertFalse(cleared.find(A).outside().isOutside());
            assertEquals(-1L, cleared.find(A).leftAt());
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void aChosenOptionSurvivesAReopenIsPerCompanionAndGoesWhenSheIsDismissed(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = open(engine, dir)) {
            CompanionRegistry reg = CompanionRegistry.load(db.database());
            reg.put(A, entry("小焰", OWNER));
            reg.put(B, entry("阿岩", OWNER));
            assertNull(reg.optionOf(A, "minecraft.hostile_mobs"), "没选过就是空,默认值由声明给");

            reg.setOption(A, "minecraft.hostile_mobs", "flee");
            reg.setOption(A, "minecraft.hostile_mobs", "nothing");   // 换掉已有的

            CompanionRegistry back = reloaded(db);
            assertEquals("nothing", back.optionOf(A, "minecraft.hostile_mobs"), "选的必须活过重开");
            assertNull(back.optionOf(B, "minecraft.hostile_mobs"), "设置是每只同伴各自的");

            back.dismissed(A);
            assertNull(back.optionOf(A, "minecraft.hostile_mobs"), "遣散之后内存里不留她的设置");
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void removeIsPermanentAndOnlyHitsTheOne(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = open(engine, dir)) {
            CompanionRegistry reg = CompanionRegistry.load(db.database());
            reg.put(A, entry("小焰", OWNER));
            reg.put(B, entry("阿岩", OWNER));

            reg.remove(A);

            assertNull(reg.find(A), "除名 = 不再存在");
            reg.remove(UUID.randomUUID());   // 删不存在的:静默
            CompanionRegistry back = reloaded(db);
            assertNull(back.find(A), "重开也不许把她带回来");
            assertEquals("阿岩", back.find(B).name(), "不许殃及别人");
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void dismissedLeavesMemoryAndTheDismissalTransactionTakesTheRow(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, RosterBook.schema(tx -> { }), StreamBook.schema(tx -> { }),
                MemoryBook.SCHEMA, QueueBook.SCHEMA, TimerBook.schema(tx -> { }), PermissionBook.schema(tx -> { }), Social.SCHEMA)) {
            CompanionRegistry reg = CompanionRegistry.load(db.database());
            reg.put(A, entry("小焰", OWNER));
            reg.put(B, entry("阿岩", OWNER));

            reg.dismissed(A);
            assertNull(reg.find(A));
            db.database().write(tx -> {
                Forgetting.companion(tx, companion -> OWNER.toString(), notice -> { }, A);
                return null;
            }).get();

            CompanionRegistry back = reloaded(db);
            assertNull(back.find(A), "遣散的事务一并删了她的那一行");
            assertEquals("阿岩", back.find(B).name());
        }
    }

    // ---- 内存里的一份 ----

    @ParameterizedTest
    @EnumSource(Engine.class)
    void ownedByIsolatesOwners(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = open(engine, dir)) {
            CompanionRegistry reg = CompanionRegistry.load(db.database());
            reg.put(A, entry("小焰", OWNER));
            reg.put(B, entry("阿岩", OTHER_OWNER));

            assertEquals(1, reg.ownedBy(OWNER).size());
            assertEquals(A, reg.ownedBy(OWNER).get(0).getKey());
            assertTrue(reg.ownedBy(UUID.randomUUID()).isEmpty());
            assertEquals(2, reg.all().size());
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void skinAndPositionUpdatesKeepEverythingElse(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = open(engine, dir)) {
            CompanionRegistry reg = CompanionRegistry.load(db.database());
            reg.put(A, entry("小焰", OWNER));
            reg.markOutside(A, Attendance.Outside.byServer("cheating at cards"));

            // 换肤 / 挪落点都不该顺手把被请出去的状态抹掉
            reg.put(A, reg.find(A).withSkin("v", "s", "skin:blue"));
            reg.put(A, reg.find(A).movedTo(Level.NETHER, new BlockPos(9, 9, 9)));

            for (CompanionRegistry.Entry back : new CompanionRegistry.Entry[] {reg.find(A), reloaded(db).find(A)}) {
                assertEquals("v", back.skinValue());
                assertEquals(Level.NETHER, back.dimension());
                assertEquals(new BlockPos(9, 9, 9), back.pos());
                assertEquals("小焰", back.name());
                assertEquals("cheating at cards", back.removedFor());
            }
        }
    }

    // ---- 快照与相等的改动 ----

    @ParameterizedTest
    @EnumSource(Engine.class)
    void aReaderHoldingAnEarlierSnapshotIsUnaffectedByALaterMutation(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = open(engine, dir)) {
            CompanionRegistry reg = CompanionRegistry.load(db.database());
            reg.put(A, entry("小焰", OWNER));
            var ownedBefore = reg.ownedBy(OWNER);
            var allBefore = reg.all();
            CompanionRegistry.Entry foundBefore = reg.find(A);

            reg.put(A, foundBefore.withSkin("v", "s", "skin:blue"));
            reg.put(B, entry("阿岩", OWNER));
            reg.dismissed(A);

            assertEquals(1, ownedBefore.size());
            assertEquals("", ownedBefore.get(0).getValue().skinValue());
            assertEquals(java.util.List.of(A), allBefore);
            assertEquals("", foundBefore.skinValue());
            assertEquals(java.util.List.of(B), reg.all());
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void aPutThatChangesNothingWritesNothingAndAChangedOneDoes(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = open(engine, dir)) {
            CompanionRegistry reg = CompanionRegistry.load(db.database());
            reg.put(A, entry("小焰", OWNER));
            db.reopen();   // 第一次的写落下了
            reg = CompanionRegistry.load(db.database());
            // 绕过名册把库里那一行改掉:之后名册再放一条相等的,库里就还是被改的样子,说明它没写
            db.run(tx -> RosterBook.put(tx, new RosterBook.Row(A.toString(), OWNER.toString(), "被绕过的", "minecraft:overworld",
                    1, 2, 3, "", "", "", Optional.empty(), "", OptionalLong.empty())));

            reg.put(A, entry("小焰", OWNER));
            reg.markReturned(A);
            db.reopen();
            assertEquals("被绕过的", db.read(RosterBook::all).get(0).name(), "an equal entry and a no-op mark wrote nothing");

            reg = CompanionRegistry.load(db.database());
            reg.put(A, entry("小焰", OWNER).withSkin("v", "s", "skin:blue"));
            db.reopen();
            assertEquals("小焰", db.read(RosterBook::all).get(0).name(), "a changed entry is written");
            assertEquals("skin:blue", db.read(RosterBook::all).get(0).skinRef());
        }
    }

    @Test
    void askingForTheRosterOfAServerThatHasNotLoadedOneIsAnError() {
        assertThrows(IllegalStateException.class, () -> CompanionRegistry.get(null));
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void aStoredReasonForBeingOutsideThatNothingKnowsFailsTheLoad(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = open(engine, dir)) {
            db.run(tx -> RosterBook.put(tx, new RosterBook.Row(A.toString(), OWNER.toString(), "小焰", "minecraft:overworld", 1, 2, 3,
                    "", "", "", Optional.of("bored"), "", OptionalLong.empty())));

            IllegalStateException failure = assertThrows(IllegalStateException.class, () -> CompanionRegistry.load(db.database()));
            assertTrue(failure.getMessage().contains("bored"));
        }
    }

    // ---- 世界身份 ----

    @ParameterizedTest
    @EnumSource(Engine.class)
    void worldIdIsMintedOnceAtLoadAndThenStable(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = open(engine, dir)) {
            CompanionRegistry reg = CompanionRegistry.load(db.database());
            String first = reg.worldId();

            assertFalse(first.isBlank());
            assertEquals(first, reg.worldId(), "同一个世界每次问都得是同一个答案");
            assertEquals(Optional.of(first), db.read(RosterBook::worldId), "读名册的那一步就把它存进了库里");
            assertEquals(first, reloaded(db).worldId(), "重开之后也不许变");
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void twoWorldsGetDifferentIds(Engine engine, @TempDir Path dir) throws Exception {
        // 这正是"换存档不会误删别的存档数据"所依赖的前提
        try (TestDb one = open(engine, Files.createDirectories(dir.resolve("one")));
             TestDb two = open(engine, Files.createDirectories(dir.resolve("two")))) {
            assertNotEquals(CompanionRegistry.load(one.database()).worldId(), CompanionRegistry.load(two.database()).worldId());
        }
    }
}
