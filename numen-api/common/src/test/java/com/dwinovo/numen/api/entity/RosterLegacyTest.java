package com.dwinovo.numen.api.entity;

import com.dwinovo.numen.api.database.LegacySavedData;
import com.dwinovo.numen.api.db.Engine;
import com.dwinovo.numen.api.db.TestDb;
import com.dwinovo.numen.api.records.RosterBook;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.StringTag;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 有数据库以前的名册文件:读出每只同伴(仍带着当时的会话)与世界身份,导入进库,同一个文件导入几次行都一样,旧文件原样留着,
 * 旧存档里现在不再用的字段读时忽略。
 */
class RosterLegacyTest {

    private static final UUID OWNER = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
    private static final UUID SHARED_WITH = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");
    private static final UUID A = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID B = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID C = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID CONVERSATION = UUID.fromString("00000000-0000-0000-0000-0000000000d1");

    private static CompoundTag companion(String name, String dimension) {
        CompoundTag c = new CompoundTag();
        c.putString("name", name);
        c.putString("owner", OWNER.toString());
        c.putString("dimension", dimension);
        c.put("pos", new IntArrayTag(new int[] {1, 2, 3}));
        return c;
    }

    /** 一份旧存档:A 带着所有现在不再用的字段,B 是旧版本"被请出去"的写法,C 只有必填的几项。 */
    private static CompoundTag oldRoster(String worldId) {
        CompoundTag a = companion("小焰", "minecraft:the_nether");
        a.putString("skinValue", "val");
        a.putString("skinSig", "sig");
        a.putString("skinRef", "skin:blue");
        a.putString("taskName", "kaleidoscope.pot.stir");
        a.putString("taskLua", "kaleidoscope.pot.stir({x = 1})");
        a.putString("taskArgs", "{\"command\":\"kaleidoscope cook 1 2 3 x\"}");
        a.putString("conversation", CONVERSATION.toString());
        a.putLong("diedAt", 12345L);
        a.putString("deathCause", "被苦力怕炸死了");
        ListTag shared = new ListTag();
        shared.add(StringTag.valueOf(SHARED_WITH.toString()));
        a.put("sharedWith", shared);
        CompoundTag outside = new CompoundTag();
        outside.putString("why", "owner");
        a.put("outside", outside);
        a.putLong("leftAt", 4200L);

        CompoundTag b = companion("阿岩", "minecraft:overworld");
        b.putString("removedFor", "cheating at cards");

        CompoundTag companions = new CompoundTag();
        companions.put(A.toString(), a);
        companions.put(B.toString(), b);
        companions.put(C.toString(), companion("小满", "minecraft:overworld"));
        CompoundTag content = new CompoundTag();
        content.put("companions", companions);
        if (worldId != null) {
            content.putString("worldId", worldId);
        }
        return content;
    }

    /** 原版存档数据的包装:gzip 的 NBT,内容在 data 一项里。 */
    private static Path write(Path dataDir, CompoundTag content) throws IOException {
        Files.createDirectories(dataDir);
        CompoundTag wrapper = new CompoundTag();
        wrapper.put("data", content);
        wrapper.putInt("DataVersion", 3955);
        Path file = dataDir.resolve(RosterLegacy.DATA_NAME + ".dat");
        NbtIo.writeCompressed(wrapper, file);
        return file;
    }

    @Test
    void decodeKeepsTheConversationAndIgnoresWhatIsNoLongerUsed() {
        RosterLegacy.Saved saved = RosterLegacy.decode(oldRoster("world-1"));

        assertEquals("world-1", saved.worldId());
        assertEquals(3, saved.companions().size());
        RosterLegacy.Old a = saved.companions().get(A);
        assertEquals(CONVERSATION, a.conversation());
        assertEquals(new CompanionRegistry.Entry("小焰", OWNER, net.minecraft.resources.ResourceKey.create(
                net.minecraft.core.registries.Registries.DIMENSION, net.minecraft.resources.ResourceLocation.parse("minecraft:the_nether")),
                new BlockPos(1, 2, 3), "val", "sig", "skin:blue", "kaleidoscope.pot.stir", "kaleidoscope.pot.stir({x = 1})",
                Attendance.Outside.byOwner(), 4200L), a.entry(), "taskArgs, sharedWith, diedAt and deathCause are not carried");
        assertNull(saved.companions().get(C).conversation());
    }

    @Test
    void theOldRemovedForFieldBecomesAServerRemoval() {
        CompanionRegistry.Entry b = RosterLegacy.decode(oldRoster(null)).companions().get(B).entry();

        assertTrue(b.outside().server());
        assertEquals("cheating at cards", b.removedFor());
    }

    @Test
    void aSaveWithoutAWorldIdDecodesWithABlankOne() {
        assertEquals("", RosterLegacy.decode(oldRoster(null)).worldId());
    }

    @Test
    void aRosterThatCannotBeReadFailsLoudlyRatherThanReadingAsEmpty() {
        CompoundTag broken = new CompoundTag();
        broken.put("companions", new CompoundTag());
        broken.getCompound("companions").put(A.toString(), new CompoundTag());

        assertThrows(IllegalStateException.class, () -> RosterLegacy.decode(broken));
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void theImportBringsInEveryCompanionAndTheWorldIdAndRunningItAgainChangesNothing(Engine engine, @TempDir Path dir) throws Exception {
        Path data = dir.resolve("world").resolve("data");
        Path file = write(data, oldRoster("world-1"));
        byte[] before = Files.readAllBytes(file);
        LegacySavedData files = new LegacySavedData(data);

        try (TestDb db = new TestDb(engine, dir, RosterBook.schema(RosterLegacy.importFrom(files)))) {
            CompanionRegistry reg = CompanionRegistry.load(db.database());

            assertEquals("world-1", reg.worldId(), "the old world id is kept, not minted anew");
            assertEquals(3, reg.all().size());
            CompanionRegistry.Entry a = reg.find(A);
            assertEquals("小焰", a.name());
            assertEquals(OWNER, a.owner());
            assertEquals(Level.NETHER, a.dimension());
            assertEquals("val", a.skinValue());
            assertEquals("kaleidoscope.pot.stir({x = 1})", a.taskLua());
            assertEquals(Attendance.Why.OWNER, a.outside().why());
            assertEquals(4200L, a.leftAt());
            assertEquals("cheating at cards", reg.find(B).removedFor());
            assertFalse(reg.find(C).outside().isOutside());
            assertEquals(-1L, reg.find(C).leftAt());

            // 再跑一遍同一个文件:结果不变
            db.run(tx -> RosterLegacy.importFrom(files).apply(tx));
            assertEquals(3, db.read(RosterBook::all).size());
            assertEquals("world-1", CompanionRegistry.load(db.database()).worldId());

            // 重开不再导入:库里改了的不被旧文件盖回去
            db.run(tx -> RosterBook.remove(tx, A.toString()));
            db.reopen();
            assertEquals(2, db.read(RosterBook::all).size());
        }
        assertArrayEquals(before, Files.readAllBytes(file), "the old file is left as it was");
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void anOldRosterWithoutAWorldIdGetsOneMintedAtLoad(Engine engine, @TempDir Path dir) throws Exception {
        Path data = dir.resolve("world").resolve("data");
        write(data, oldRoster(null));

        try (TestDb db = new TestDb(engine, dir, RosterBook.schema(RosterLegacy.importFrom(new LegacySavedData(data))))) {
            assertEquals(java.util.Optional.empty(), db.read(RosterBook::worldId), "the import stored none");
            String minted = CompanionRegistry.load(db.database()).worldId();
            assertFalse(minted.isBlank());
            assertEquals(minted, CompanionRegistry.load(db.database()).worldId());
            assertEquals(3, CompanionRegistry.load(db.database()).all().size());
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void withNoOldFileTheImportDoesNothing(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, RosterBook.schema(RosterLegacy.importFrom(new LegacySavedData(dir.resolve("nothing")))))) {
            assertTrue(db.read(RosterBook::all).isEmpty());
            assertEquals(java.util.Optional.empty(), db.read(RosterBook::worldId));
        }
    }
}
