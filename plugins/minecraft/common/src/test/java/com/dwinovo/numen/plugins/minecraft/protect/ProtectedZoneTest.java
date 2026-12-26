package com.dwinovo.numen.plugins.minecraft.protect;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;

import com.dwinovo.numen.api.Questions;
import com.dwinovo.numen.api.permission.Action;
import com.dwinovo.numen.permission.Say;
import com.dwinovo.numen.plugins.minecraft.NumenApiFixture;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.ByteTag;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.ShortTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.DimensionDataStorage;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

@org.junit.jupiter.api.Tag("mc")
class ProtectedZoneTest {

    @BeforeAll
    static void boot() {
        NumenApiFixture.install();
    }

    private static ResourceKey<Level> dim(String path) {
        return ResourceKey.create(Registries.DIMENSION, new ResourceLocation(path));
    }

    @Test
    void homeProtectionIsRegisteredInThePermissionGate() {
        assertTrue(Questions.PERMIT.answerers().values().stream().anyMatch(HomeProtection.class::isInstance));
    }

    // ==================== 几何 ====================

    @Test
    void boxIsAnInclusiveChebyshevCube() {
        ResourceKey<Level> overworld = dim("overworld");
        ProtectedZone.Box b = ProtectedZone.Box.around(overworld, new BlockPos(10, 64, -5), 2,
                false, "家");
        // 角点在内(闭区间),再外一格就不在了
        assertTrue(b.covers(8, 62, -7));
        assertTrue(b.covers(12, 66, -3));
        assertTrue(b.covers(10, 64, -5));
        assertFalse(b.covers(13, 64, -5));
        assertFalse(b.covers(10, 61, -5));
        assertFalse(b.covers(10, 64, -2));      // z 越界
        assertEquals(5 * 5 * 5, b.volume());
    }

    @Test
    void radiusIsClampedToTheCeiling() {
        ProtectedZone.Box b = ProtectedZone.Box.around(dim("overworld"), BlockPos.ZERO,
                ProtectedZone.MAX_RADIUS + 10_000, false, "巨物");
        assertEquals(ProtectedZone.MAX_RADIUS, b.maxX());
        assertEquals(-ProtectedZone.MAX_RADIUS, b.minX());
    }

    @Test
    void snapshotOnlyCarriesItsOwnDimension() {
        ResourceKey<Level> overworld = dim("overworld");
        List<ProtectedZone.Box> all = List.of(
                ProtectedZone.Box.around(overworld, BlockPos.ZERO, 4, false, "主世界"),
                ProtectedZone.Box.around(dim("the_nether"), BlockPos.ZERO, 4, false, "下界"));
        ProtectedZone.Snapshot over = ProtectedZone.snapshotFor(all, overworld);
        assertEquals(1, over.boxes().size());
        assertEquals("主世界", over.boxes().get(0).label());
        assertNotNull(over.firstHit(0, 0, 0));
        // 别的维度里这个位置没有盒子
        ProtectedZone.Snapshot end = ProtectedZone.snapshotFor(all, dim("the_end"));
        assertNull(end.firstHit(0, 0, 0));
        assertTrue(end.isEmpty());
    }

    // ==================== 口径 ====================

    @Test
    void emptySnapshotNeverBlocks() {
        assertTrue(ProtectedZone.Snapshot.EMPTY.isEmpty());
        assertFalse(ProtectedZone.Snapshot.EMPTY.blocksAutonomousBreak(0, 0, 0, null));
        assertFalse(ProtectedZone.Snapshot.EMPTY.blocksPlacement(0, 0, 0));
        assertNull(ProtectedZone.Snapshot.EMPTY.hitBox(0, 0, 0));
    }

    @Test
    void strictBoxBlocksEverythingAndForbidsPlacement() {
        ProtectedZone.Snapshot snap = new ProtectedZone.Snapshot(List.of(
                ProtectedZone.Box.around(dim("overworld"), new BlockPos(0, 64, 0), 3, true, "圈死")));
        // strict 分支不看方块是什么 —— 传 null 也拦得住,正是"整盒"的意思
        assertTrue(snap.blocksAutonomousBreak(0, 64, 0, null));
        assertTrue(snap.blocksAutonomousBreak(1, 65, 1, null));
        // strict 盒连放置也禁
        assertTrue(snap.blocksPlacement(0, 64, 0));
        // 盒外照常
        assertFalse(snap.blocksAutonomousBreak(9, 64, 0, null));
        assertFalse(snap.blocksPlacement(9, 64, 0));
    }

    @Test
    void defaultBoxProtectsPlayerBuiltButLeavesTerrainDiggable() {
        ProtectedZone.Snapshot snap = new ProtectedZone.Snapshot(List.of(
                ProtectedZone.Box.around(dim("overworld"), new BlockPos(0, 64, 0), 3, false, "家")));

        // 人造:一切带方块实体的功能方块
        assertTrue(snap.blocksAutonomousBreak(0, 64, 0, Blocks.CHEST.defaultBlockState()));
        // 天然地形:照挖 —— 这就是"能在地下挖个室,但拆不动房子"
        assertFalse(snap.blocksAutonomousBreak(0, 64, 0, Blocks.DIRT.defaultBlockState()));
        assertFalse(snap.blocksAutonomousBreak(0, 64, 0, Blocks.STONE.defaultBlockState()));
        assertFalse(snap.blocksAutonomousBreak(0, 64, 0, Blocks.IRON_ORE.defaultBlockState()));
        // 默认口径不禁放(在自家盖东西是正当请求)
        assertFalse(snap.blocksPlacement(0, 64, 0));
    }

    @Test
    void isPlayerBuiltReadsBlockEntities() {
        assertTrue(ProtectedZone.isPlayerBuilt(Blocks.CHEST.defaultBlockState()), "箱子带方块实体,是人造");
        assertTrue(ProtectedZone.isPlayerBuilt(Blocks.FURNACE.defaultBlockState()), "熔炉同上");
        assertTrue(ProtectedZone.isPlayerBuilt(Blocks.HOPPER.defaultBlockState()), "漏斗同上");
        assertTrue(ProtectedZone.isPlayerBuilt(Blocks.SHULKER_BOX.defaultBlockState()), "潜影盒同上");
        assertFalse(ProtectedZone.isPlayerBuilt(Blocks.DIRT.defaultBlockState()));
        assertFalse(ProtectedZone.isPlayerBuilt(Blocks.STONE.defaultBlockState()));
        assertFalse(ProtectedZone.isPlayerBuilt(Blocks.AIR.defaultBlockState()));
        assertFalse(ProtectedZone.isPlayerBuilt(null));
    }

    @Test
    void overlappingStrictZoneCannotBeHiddenByAnEarlierNormalZone() {
        ProtectedZone.Snapshot snap = new ProtectedZone.Snapshot(List.of(
                ProtectedZone.Box.around(dim("overworld"), BlockPos.ZERO, 8, false, "普通"),
                ProtectedZone.Box.around(dim("overworld"), BlockPos.ZERO, 4, true, "严格")));
        assertTrue(snap.blocksAutonomousBreak(0, 0, 0, Blocks.STONE.defaultBlockState()),
                "必须按所有命中区中最严格的规则判定,不能只看第一个盒子");
    }

    @Test
    void overlappingStrictZoneStillForbidsPlacement() {
        ProtectedZone.Snapshot snap = new ProtectedZone.Snapshot(List.of(
                ProtectedZone.Box.around(dim("overworld"), BlockPos.ZERO, 8, false, "普通"),
                ProtectedZone.Box.around(dim("overworld"), BlockPos.ZERO, 4, true, "严格")));
        assertTrue(snap.blocksPlacement(0, 0, 0));
    }

    @Test
    void commonMasonryAndLogsAreRecognizedAsBuildingMaterials() {
        for (var block : List.of(Blocks.COBBLESTONE, Blocks.BRICKS, Blocks.STONE_BRICKS,
                Blocks.COBBLED_DEEPSLATE, Blocks.OAK_LOG, Blocks.STRIPPED_OAK_LOG,
                Blocks.GLASS_PANE, Blocks.STONE_STAIRS, Blocks.STONE_SLAB,
                Blocks.WHITE_CONCRETE, Blocks.OAK_PLANKS)) {
            assertTrue(ProtectedZone.isPlayerBuilt(block.defaultBlockState()),
                    "建材不应被当作天然开路材料: " + block);
        }
    }

    private static HomeProtection guard(boolean strict) {
        return new HomeProtection(new ProtectedZone.Snapshot(List.of(
                ProtectedZone.Box.around(Level.OVERWORLD, BlockPos.ZERO, 8, strict, "家"))));
    }

    @Test
    void normalProtectionDeniesBuildingDamageButDoesNotGrantOtherActions() {
        HomeProtection zone = guard(false);
        assertEquals(Say.DENY, zone.answer(Action.breakBlock(BlockPos.ZERO, Blocks.CHEST.defaultBlockState()), null).say());
        assertEquals(Say.ABSTAIN, zone.answer(Action.breakBlock(BlockPos.ZERO, Blocks.STONE.defaultBlockState()), null).say());
        assertEquals(Say.ABSTAIN, zone.answer(Action.place(BlockPos.ZERO, Blocks.AIR.defaultBlockState(), null), null).say());
        assertEquals(Say.ABSTAIN, zone.answer(Action.breakBlock(new BlockPos(9, 0, 0),
                Blocks.OAK_PLANKS.defaultBlockState()), null).say());
    }

    @Test
    void strictAndUnreadableZonesBlockTerrainChangesOnly() {
        var ore = Blocks.IRON_ORE.defaultBlockState();
        for (HomeProtection zone : List.of(guard(true), new HomeProtection(null))) {
            assertEquals(Say.DENY, zone.answer(Action.breakBlock(BlockPos.ZERO, ore), null).say());
            assertEquals(Say.DENY, zone.answer(Action.place(BlockPos.ZERO, ore, null), null).say());
            assertEquals(Say.ABSTAIN, zone.answer(Action.useBlock(BlockPos.ZERO, ore), null).say());
        }
    }

    @Test
    void planningSnapshotIsIndependentOfLaterRegistryChanges() {
        ProtectedZoneRegistry registry = new ProtectedZoneRegistry();
        registry.add(ProtectedZone.Box.around(Level.OVERWORLD, BlockPos.ZERO, 8, true, "家"));
        registry.add(ProtectedZone.Box.around(Level.NETHER, BlockPos.ZERO, 8, true, "地狱"));
        ProtectedZone.Snapshot snapshot = registry.snapshotFor(Level.OVERWORLD);
        assertEquals(1, registry.removeAt(Level.OVERWORLD, BlockPos.ZERO));
        assertTrue(snapshot.blocksPlacement(0, 0, 0));
        assertFalse(registry.snapshotFor(Level.OVERWORLD).blocksPlacement(0, 0, 0));
        assertTrue(registry.snapshotFor(Level.NETHER).blocksPlacement(0, 0, 0));
    }

    // ==================== 落盘 ====================

    @Test
    void repeatingTheSameProtectionDoesNotConsumeAnotherSlot() {
        ProtectedZoneRegistry registry = new ProtectedZoneRegistry();
        ProtectedZone.Box home = ProtectedZone.Box.around(dim("overworld"),
                new BlockPos(20, 70, -30), 64, true, "家");
        registry.add(home);
        registry.setDirty(false);

        assertEquals(home, registry.add(home));
        assertEquals(1, registry.all().size());
        assertFalse(registry.isDirty(), "重复确认不能改存档或占用新的保护区名额");
    }

    @Test
    void anExistingProtectionCanBeConfirmedEvenWhenTheRegistryIsFull() {
        ProtectedZoneRegistry registry = new ProtectedZoneRegistry();
        for (int i = 0; i < ProtectedZone.MAX_ZONES; i++) {
            registry.add(ProtectedZone.Box.around(dim("overworld"),
                    new BlockPos(i * 100, 64, 0), 8, true, "家" + i));
        }
        ProtectedZone.Box first = registry.all().get(0);
        assertEquals(first, registry.add(first));
        assertEquals(ProtectedZone.MAX_ZONES, registry.all().size());
    }

    @Test
    void registrySurvivesACodecRoundTrip() {
        ProtectedZoneRegistry reg = new ProtectedZoneRegistry();
        reg.add(ProtectedZone.Box.around(dim("overworld"), new BlockPos(120, 70, -300), 32, false, "基地"));
        reg.add(ProtectedZone.Box.around(dim("the_nether"), new BlockPos(8, 40, 8), 16, true, "传送门厅"));

        CompoundTag tag = reg.save(new CompoundTag());
        ProtectedZoneRegistry back = ProtectedZoneRegistry.load(tag);

        assertEquals(2, back.all().size());
        ProtectedZone.Box first = back.all().get(0);
        assertEquals(dim("overworld"), first.dimension());
        assertEquals("基地", first.label());
        assertFalse(first.strict());
        assertEquals(120 - 32, first.minX());
        assertEquals(-300 + 32, first.maxZ());
        ProtectedZone.Box second = back.all().get(1);
        assertEquals(dim("the_nether"), second.dimension());
        assertTrue(second.strict(), "strict 标志必须活过往返");
    }

    @Test
    void absentDataIsEmptyButUnreadableDataBlocksEditsAndCannotBeOverwritten() {
        assertEquals(0, ProtectedZoneRegistry.load(new CompoundTag()).all().size());
        CompoundTag junk = new CompoundTag();
        junk.putString("zones", "not-a-list");
        ProtectedZoneRegistry broken = ProtectedZoneRegistry.load(junk);
        assertThrows(IllegalStateException.class, () -> broken.snapshotFor(Level.OVERWORLD));
        assertThrows(IllegalStateException.class, () -> broken.save(new CompoundTag()));
    }

    @Test
    void zeroRadiusCoversOnlyTheCenterCell() {
        ProtectedZone.Box b = ProtectedZone.Box.around(Level.OVERWORLD, BlockPos.ZERO, 0, true, "单格");
        assertEquals(1, b.volume());
        assertTrue(b.covers(BlockPos.ZERO));
        assertFalse(b.covers(BlockPos.ZERO.above()));
    }

    private static final String DATA_NAME = "numen_protected_zones";
    private static final String[] COORD_FIELDS = {
            "min_x", "min_y", "min_z", "max_x", "max_y", "max_z"
    };

    private static CompoundTag validBoxTag() {
        CompoundTag box = new CompoundTag();
        box.putString("dimension", "minecraft:overworld");
        box.putInt("min_x", 0);
        box.putInt("min_y", 60);
        box.putInt("min_z", -5);
        box.putInt("max_x", 10);
        box.putInt("max_y", 70);
        box.putInt("max_z", 5);
        return box;
    }

    private static CompoundTag wrapZones(CompoundTag... entries) {
        ListTag list = new ListTag();
        for (CompoundTag entry : entries) {
            list.add(entry);
        }
        CompoundTag root = new CompoundTag();
        root.put("zones", list);
        return root;
    }

    private static void assertUnreadable(ProtectedZoneRegistry registry) {
        assertFalse(registry.isDirty());
        assertThrows(IllegalStateException.class, registry::all);
        assertThrows(IllegalStateException.class, registry::isEmpty);
        assertThrows(IllegalStateException.class, () -> registry.snapshotFor(Level.OVERWORLD));
        assertThrows(IllegalStateException.class, () -> registry.add(
                ProtectedZone.Box.around(Level.OVERWORLD, BlockPos.ZERO, 4, false, "test")));
        assertThrows(IllegalStateException.class, () -> registry.removeAt(Level.OVERWORLD, BlockPos.ZERO));
        assertThrows(IllegalStateException.class, () -> registry.removeIndex(1));
        assertThrows(IllegalStateException.class, registry::clear);
        assertThrows(IllegalStateException.class, () -> registry.save(new CompoundTag()));
        assertFalse(registry.isDirty());
    }

    private static byte[] compressedSavedData(CompoundTag data) throws Exception {
        CompoundTag wrapper = new CompoundTag();
        wrapper.put("data", data);
        return compressedWrapper(wrapper);
    }

    private static byte[] compressedWrapper(CompoundTag wrapper) throws Exception {
        wrapper.putInt("DataVersion", SharedConstants.getCurrentVersion().getDataVersion().getVersion());
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        NbtIo.writeCompressed(wrapper, out);
        return out.toByteArray();
    }

    private static String sha256(byte[] data) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
    }

    private static void assertCorruptFilePreserved(Path tempDir, byte[] payload) throws Exception {
        Path dataFile = tempDir.resolve(DATA_NAME + ".dat");
        Files.write(dataFile, payload);
        String beforeHash = sha256(payload);

        DimensionDataStorage storage = new DimensionDataStorage(tempDir.toFile(), DataFixers.getDataFixer());
        ProtectedZoneRegistry registry = ProtectedZoneRegistry.getOrCreate(storage, dataFile);
        assertUnreadable(registry);

        storage.save();
        byte[] after = Files.readAllBytes(dataFile);
        assertArrayEquals(payload, after);
        assertEquals(beforeHash, sha256(after));
        assertUnreadable(ProtectedZoneRegistry.getOrCreate(storage, dataFile));
    }

    @Test
    void unreadableRegistryLocksEveryEntryPointWithoutBecomingDirty() {
        CompoundTag invalid = new CompoundTag();
        invalid.putString("zones", "corrupt");
        assertUnreadable(ProtectedZoneRegistry.load(invalid));
    }

    @Test
    void invalidZonesRootLocksReadOnlyWhileEmptyRootAndEmptyListRemainWritable() {
        CompoundTag intZones = new CompoundTag();
        intZones.putInt("zones", 1);
        assertUnreadable(ProtectedZoneRegistry.load(intZones));

        CompoundTag stringZones = new CompoundTag();
        stringZones.putString("zones", "not-a-list");
        assertUnreadable(ProtectedZoneRegistry.load(stringZones));

        CompoundTag compoundZones = new CompoundTag();
        compoundZones.put("zones", new CompoundTag());
        assertUnreadable(ProtectedZoneRegistry.load(compoundZones));

        ListTag stringList = new ListTag();
        stringList.add(StringTag.valueOf("bad"));
        CompoundTag nonCompoundList = new CompoundTag();
        nonCompoundList.put("zones", stringList);
        assertUnreadable(ProtectedZoneRegistry.load(nonCompoundList));

        CompoundTag missingZones = new CompoundTag();
        missingZones.putString("other", "value");
        assertUnreadable(ProtectedZoneRegistry.load(missingZones));

        for (CompoundTag empty : List.of(new CompoundTag(), wrapZones())) {
            ProtectedZoneRegistry writable = ProtectedZoneRegistry.load(empty);
            assertTrue(writable.isEmpty());
            assertFalse(writable.isDirty());
            ProtectedZone.Box box = ProtectedZone.Box.around(Level.OVERWORLD, BlockPos.ZERO, 4, false, "ok");
            assertEquals(box, writable.add(box));
            assertTrue(writable.isDirty());
            assertEquals(List.of(box), ProtectedZoneRegistry.load(writable.save(new CompoundTag())).all());
        }
    }

    @Test
    void mixedValidAndInvalidEntriesLockTheWholeRegistryReadOnly() {
        CompoundTag bad = validBoxTag();
        bad.putString("strict", "true");
        assertUnreadable(ProtectedZoneRegistry.load(wrapZones(validBoxTag(), bad)));

        CompoundTag missingCoord = validBoxTag();
        missingCoord.remove("max_z");
        assertUnreadable(ProtectedZoneRegistry.load(wrapZones(validBoxTag(), missingCoord)));
    }

    @Test
    void strictAndLabelUseDefaultsWhenAbsentAndRejectWrongTypes() {
        ProtectedZoneRegistry defaults = ProtectedZoneRegistry.load(wrapZones(validBoxTag()));
        assertEquals(1, defaults.all().size());
        assertFalse(defaults.all().get(0).strict());
        assertEquals("protected", defaults.all().get(0).label());

        for (byte validStrict : new byte[] { 0, 1 }) {
            CompoundTag box = validBoxTag();
            box.put("strict", ByteTag.valueOf(validStrict));
            ProtectedZoneRegistry loaded = ProtectedZoneRegistry.load(wrapZones(box));
            assertEquals(validStrict == 1, loaded.all().get(0).strict());
        }

        List<Tag> badStrictValues = List.of(
                StringTag.valueOf("true"),
                IntTag.valueOf(1),
                IntTag.valueOf(256),
                LongTag.valueOf(1L),
                DoubleTag.valueOf(1.0D),
                ByteTag.valueOf((byte) 2),
                ByteTag.valueOf((byte) -1),
                new CompoundTag());
        for (Tag badStrict : badStrictValues) {
            CompoundTag box = validBoxTag();
            box.put("strict", badStrict);
            assertUnreadable(ProtectedZoneRegistry.load(wrapZones(box)));
        }

        List<Tag> badLabelValues = List.of(
                IntTag.valueOf(1),
                ByteTag.valueOf((byte) 1),
                new CompoundTag(),
                new ListTag());
        for (Tag badLabel : badLabelValues) {
            CompoundTag box = validBoxTag();
            box.put("label", badLabel);
            assertUnreadable(ProtectedZoneRegistry.load(wrapZones(box)));
        }
    }

    @Test
    void coordinatesAcceptOnlyByteShortIntAndRejectWiderOrFloatingTags() {
        CompoundTag narrowInts = validBoxTag();
        narrowInts.put("min_x", ByteTag.valueOf((byte) -5));
        narrowInts.put("min_y", ShortTag.valueOf((short) 64));
        narrowInts.put("min_z", IntTag.valueOf(-100));
        narrowInts.put("max_x", ByteTag.valueOf((byte) 5));
        narrowInts.put("max_y", ShortTag.valueOf((short) 80));
        narrowInts.put("max_z", IntTag.valueOf(100));
        ProtectedZone.Box loaded = ProtectedZoneRegistry.load(wrapZones(narrowInts)).all().get(0);
        assertEquals(-5, loaded.minX());
        assertEquals(64, loaded.minY());
        assertEquals(-100, loaded.minZ());
        assertEquals(5, loaded.maxX());
        assertEquals(80, loaded.maxY());
        assertEquals(100, loaded.maxZ());

        List<Tag> badCoords = List.of(
                FloatTag.valueOf(1.0F),
                DoubleTag.valueOf(1.0D),
                LongTag.valueOf(9_000_000_000L),
                StringTag.valueOf("1"));
        for (String field : COORD_FIELDS) {
            for (Tag badCoord : badCoords) {
                CompoundTag box = validBoxTag();
                box.put(field, badCoord);
                assertUnreadable(ProtectedZoneRegistry.load(wrapZones(box)));
            }
        }
    }

    @Test
    void dimensionRejectsWrongTagTypesAndInvalidResourceLocations() {
        List<Tag> badDimensions = List.of(
                IntTag.valueOf(1),
                ByteTag.valueOf((byte) 1),
                new CompoundTag(),
                StringTag.valueOf("Invalid Dim!"),
                StringTag.valueOf("minecraft:UpperCase"),
                StringTag.valueOf("minecraft:bad:id"));
        for (Tag badDimension : badDimensions) {
            CompoundTag box = validBoxTag();
            box.put("dimension", badDimension);
            assertUnreadable(ProtectedZoneRegistry.load(wrapZones(box)));
        }
    }

    @Test
    void corruptRandomBytesAreLockedReadOnlyAndPreserved(@TempDir Path tempDir) throws Exception {
        assertCorruptFilePreserved(tempDir, new byte[] { 0x13, 0x37, (byte) 0xFF, 0x00, 0x42, 0x7F });
    }

    @Test
    void emptyDataFileIsLockedReadOnlyAndPreserved(@TempDir Path tempDir) throws Exception {
        assertCorruptFilePreserved(tempDir, new byte[0]);
    }

    @Test
    void truncatedGzipDataFileIsLockedReadOnlyAndPreserved(@TempDir Path tempDir) throws Exception {
        byte[] valid = compressedSavedData(wrapZones(validBoxTag()));
        byte[] truncated = Arrays.copyOf(valid, Math.max(1, valid.length / 2));
        assertCorruptFilePreserved(tempDir, truncated);
    }

    @Test
    void validGzipWithCorruptInnerZonesIsLockedReadOnlyAndPreserved(@TempDir Path tempDir) throws Exception {
        CompoundTag inner = new CompoundTag();
        inner.putString("zones", "corrupt");
        assertCorruptFilePreserved(tempDir, compressedSavedData(inner));
    }

    @Test
    void missingOuterDataLocksProtectedZones(@TempDir Path dir) throws Exception {
        assertCorruptFilePreserved(dir, compressedWrapper(wrapZones(validBoxTag())));
    }

    @Test
    void wrongOuterDataTypeLocksProtectedZones(@TempDir Path dir) throws Exception {
        CompoundTag root = new CompoundTag();
        root.putString("data", "not a compound");
        assertCorruptFilePreserved(dir, compressedWrapper(root));
    }

    @Test
    void emptyLegacyDataCompoundIsWritable(@TempDir Path dir) throws Exception {
        Path file = dir.resolve(DATA_NAME + ".dat");
        Files.write(file, compressedSavedData(new CompoundTag()));
        DimensionDataStorage storage = new DimensionDataStorage(dir.toFile(), DataFixers.getDataFixer());
        ProtectedZoneRegistry registry = ProtectedZoneRegistry.getOrCreate(storage, file);
        assertTrue(registry.isEmpty());
        ProtectedZone.Box box = ProtectedZone.Box.around(Level.OVERWORLD, BlockPos.ZERO, 4, true, "home");
        registry.add(box);
        storage.save();
        DimensionDataStorage reloaded = new DimensionDataStorage(dir.toFile(), DataFixers.getDataFixer());
        assertEquals(List.of(box), ProtectedZoneRegistry.getOrCreate(reloaded, file).all());
    }

    @Test
    void directoryAtDataFilePathLocksRegistryReadOnly(@TempDir Path tempDir) throws Exception {
        Path dataFile = tempDir.resolve(DATA_NAME + ".dat");
        Files.createDirectory(dataFile);

        DimensionDataStorage storage = new DimensionDataStorage(tempDir.toFile(), DataFixers.getDataFixer());
        ProtectedZoneRegistry registry = ProtectedZoneRegistry.getOrCreate(storage, dataFile);
        assertUnreadable(registry);

        storage.save();
        assertTrue(Files.isDirectory(dataFile));
        try (var children = Files.list(dataFile)) {
            assertEquals(0, children.count());
        }
    }

    @Test
    void absentDataFileCreatesWritableRegistryThatRoundTripsAcrossDimensions(@TempDir Path tempDir) {
        Path dataFile = tempDir.resolve(DATA_NAME + ".dat");
        assertTrue(Files.notExists(dataFile));

        DimensionDataStorage writer = new DimensionDataStorage(tempDir.toFile(), DataFixers.getDataFixer());
        ProtectedZoneRegistry created = ProtectedZoneRegistry.getOrCreate(writer, dataFile);
        assertTrue(created.isEmpty());
        assertFalse(created.isDirty());

        ProtectedZone.Box overworld = ProtectedZone.Box.around(Level.OVERWORLD, new BlockPos(10, 64, -20), 16, false, "base");
        ProtectedZone.Box nether = ProtectedZone.Box.around(Level.NETHER, new BlockPos(4, 72, 8), 12, true, "portal");
        ProtectedZone.Box end = ProtectedZone.Box.around(Level.END, new BlockPos(0, 60, 0), 8, true, "spawn");
        assertEquals(overworld, created.add(overworld));
        assertEquals(nether, created.add(nether));
        assertEquals(end, created.add(end));
        assertTrue(created.isDirty());
        writer.save();
        assertTrue(Files.exists(dataFile));

        DimensionDataStorage reader = new DimensionDataStorage(tempDir.toFile(), DataFixers.getDataFixer());
        ProtectedZoneRegistry reloaded = ProtectedZoneRegistry.getOrCreate(reader, dataFile);
        assertFalse(reloaded.isDirty());
        assertEquals(List.of(overworld, nether, end), reloaded.all());
    }
}
