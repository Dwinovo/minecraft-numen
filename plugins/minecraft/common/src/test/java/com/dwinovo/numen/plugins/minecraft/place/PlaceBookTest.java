package com.dwinovo.numen.plugins.minecraft.place;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Stream;

import com.dwinovo.numen.script.ApiError;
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
import net.minecraft.nbt.TagParser;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.world.level.Level;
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

/** 精确指定与歧义、标签合并、跨维度拒绝、旧存档往返。 */
class PlaceBookTest {

    @BeforeAll
    static void boot() {
        com.dwinovo.numen.plugins.minecraft.pathing.Vanilla.boot();
    }

    private static ResourceKey<Level> overworld() {
        return ResourceKey.create(Registries.DIMENSION, new ResourceLocation("overworld"));
    }

    private static ResourceKey<Level> nether() {
        return ResourceKey.create(Registries.DIMENSION, new ResourceLocation("the_nether"));
    }

    private static ResourceKey<Level> end() {
        return ResourceKey.create(Registries.DIMENSION, new ResourceLocation("the_end"));
    }

    private static PlaceBook book() {
        return new PlaceBook();
    }

    private static PlaceBook.Place put(PlaceBook b, String name, String tags, BlockPos pos) {
        return b.remember(name, PlaceBook.splitTags(tags), overworld(), pos, "minecraft:chest", "");
    }

    // ==================== 1. 认得出说法 ====================

    @Test
    void theOwnersWordingLandsOnTheOneSheMeant() {
        PlaceBook b = book();
        put(b, "床旁边的箱子", "床边,常用", new BlockPos(10, 64, 10));
        put(b, "矿洞箱子", "矿石,下矿", new BlockPos(200, 18, -300));

        // 主人的原话里就有那个说法:这正是"不用上下文"的前提
        assertEquals("床旁边的箱子", b.find("床旁边的箱子").place().name());
        // 词条也能当键:"把矿石收进那个箱子"
        assertEquals("矿洞箱子", b.find("矿石").place().name());
        // 半个词:名字里含"矿洞"的只有一条,直接命中
        assertEquals("矿洞箱子", b.find("矿洞").place().name());
        // 但"箱子"两条名字里都有 —— 报候选而不是随便挑一个:
        // 随便挑正是"去了矿洞那个箱子"的老毛病
        assertFalse(b.find("箱子").found());
        assertEquals(2, b.find("箱子").candidates().size());
    }

    @Test
    void wordingDriftStillMatches() {
        PlaceBook b = book();
        put(b, "Bed Side Chest", "bed,home", new BlockPos(0, 64, 0));
        // 大小写、空格、下划线折成同一个词
        assertEquals("Bed Side Chest", b.find("bed_side_chest").place().name());
        assertEquals("Bed Side Chest", b.find("BEDSIDECHEST").place().name());
        assertEquals(PlaceBook.normalize("床边 的_箱子"), PlaceBook.normalize("床边的箱子"));
    }

    @Test
    void ambiguityReportsCandidatesInsteadOfGuessing() {
        PlaceBook b = book();
        put(b, "楼上的箱子", "家,常用", new BlockPos(1, 64, 1));
        put(b, "楼下的箱子", "家,矿石", new BlockPos(1, 30, 1));

        // "家"同时命中两条,且都在名字里 —— 猜一个错的比说"我不确定"更贵
        PlaceBook.Match m = b.find("家");
        assertFalse(m.found(), "同分必须报歧义,不能挑一个");
        assertEquals(2, m.candidates().size());
        // 报出来的候选带着坐标与词条,同一轮里就能改对
        assertTrue(m.candidates().get(0).line().contains("@1,"));
    }

    @Test
    void unknownQueryListsEverythingItHas() {
        PlaceBook b = book();
        put(b, "家里的工作台", "家,工作台", new BlockPos(3, 64, 3));
        String miss = b.renderMiss("那个东西", b.find("那个东西"));
        assertTrue(miss.contains("家里的工作台"), "查不到要把现有地点列出来");
        assertTrue(miss.contains("tags"));
    }

    @Test
    void emptyBookSaysHowToFillIt() {
        PlaceBook b = book();
        String miss = b.renderMiss("家", b.find("家"));
        assertTrue(miss.contains("empty"), "空表也要说清下一步怎么做");
    }

    // ==================== 2. 记得住用途 ====================

    @Test
    void retaggingTheSameNameInOneDimensionMergesInsteadOfReplacing() {
        PlaceBook b = book();
        put(b, "矿洞箱子", "矿石", new BlockPos(200, 18, -300));
        // 以后顺手再补两个词条 —— 词条是攒出来的,不是一次说全的
        PlaceBook.Place p = put(b, "矿洞箱子", "石头,常用", new BlockPos(200, 18, -300));
        assertEquals(1, b.all().size(), "同名是更新不是新增");
        assertEquals(List.of("矿石", "石头", "常用"), p.tags());
        // 名字写法漂移也算同名
        put(b, "矿洞 箱子", "下矿", new BlockPos(200, 18, -300));
        assertEquals(1, b.all().size());
    }

    @Test
    void sameNameInAnotherDimensionGetsItsOwnEntry() {
        PlaceBook b = book();
        put(b, "仓库", "主世界", new BlockPos(1, 64, 1));
        PlaceBook.Place nether = b.remember("仓库", List.of("下界"), nether(),
                new BlockPos(2, 64, 2), "minecraft:chest", "");
        assertNotNull(nether);
        assertEquals(2, b.all().size(), "同名地点不能跨维度覆盖");
        assertEquals(2, b.find("仓库").candidates().size(), "跨维度同名应提示歧义");
    }

    @Test
    void renamingPositionKeepsTheOriginalCreationTime() {
        PlaceBook b = book();
        PlaceBook.Place first = put(b, "家", "常用", new BlockPos(0, 64, 0));
        PlaceBook.Place again = b.remember("家", List.of("床边"), overworld(),
                new BlockPos(9, 70, 9), "minecraft:bed", "搬到新家了");
        assertEquals(first.since(), again.since(), "记下那天不该因为改坐标而变");
        assertEquals(9, again.x());
        assertEquals("搬到新家了", again.note());
    }

    @Test
    void tagsAreSplitOnEverySeparatorPeopleActuallyType() {
        assertEquals(List.of("床边", "矿石", "常用"),
                PlaceBook.splitTags("床边,矿石、常用"));
        assertEquals(List.of("bed", "ore", "home"), PlaceBook.splitTags("bed ore;home"));
        assertTrue(PlaceBook.splitTags("  ").isEmpty());
    }

    @Test
    void quotesAroundANameAreNotPartOfIt() {
        assertEquals("家里的工作台", PlaceBook.cleanName("「家里的工作台」"));
        assertEquals("home", PlaceBook.cleanName("\"home\""));
        assertEquals("床边的箱子", PlaceBook.cleanName("  床边的箱子  "));
    }

    @Test
    void theBookIsBounded() {
        PlaceBook b = book();
        for (int i = 0; i < PlaceBook.MAX_PLACES; i++) {
            assertNotNull(b.remember("p" + i, List.of(), overworld(),
                    new BlockPos(i, 1, 0), "minecraft:chest", ""));
        }
        assertNull(b.remember("one-too-many", List.of(), overworld(),
                new BlockPos(0, 0, 0), "minecraft:chest", ""), "到上限就明说,不要静默丢掉旧的");
        // 但同名更新仍然可以
        assertNotNull(put(b, "p0", "常用", new BlockPos(0, 1, 0)));
    }

    @Test
    void forgetRequiresExactNameInTheCurrentDimension() {
        PlaceBook b = book();
        put(b, "床旁边的箱子", "床边", new BlockPos(10, 64, 10));
        assertFalse(b.forget("床边", overworld()), "标签不能作为删除键");
        assertTrue(b.forget("床旁边的箱子", overworld()), "删除必须使用精确名称");
        assertTrue(b.isEmpty());
        assertFalse(b.forget("床旁边的箱子", overworld()));
    }

    @Test
    void forgetDoesNotCrossDimensions() {
        PlaceBook b = book();
        put(b, "仓库", "主世界", new BlockPos(1, 64, 1));
        b.remember("仓库", List.of("下界"), nether(), new BlockPos(2, 64, 2), "minecraft:chest", "");
        assertTrue(b.forget("仓库", nether()));
        assertEquals(1, b.all().size());
        assertEquals(PlaceBook.dimId(overworld()), PlaceBook.dimId(b.all().get(0).dimension()));
    }

    // ==================== 3. 落盘不丢 ====================

    @Test
    void codecRoundTripKeepsDimensionAndTags() {
        PlaceBook b = book();
        put(b, "床旁边的箱子", "床边,常用", new BlockPos(10, 64, 10));
        b.remember("地狱门", List.of("下矿"), nether(), new BlockPos(-40, 70, 40),
                "minecraft:obsidian", "回主世界用");

        PlaceBook restored = PlaceBook.load(b.save(new CompoundTag()));
        assertEquals(2, restored.all().size());
        PlaceBook.Place p = restored.find("床旁边的箱子").place();
        assertNotNull(p);
        assertEquals(10, p.x());
        assertEquals(64, p.y());
        assertEquals(10, p.z());
        assertEquals(List.of("床边", "常用"), p.tags());
        // 维度必须活下来:不存维度的话主世界与地狱的两条在记录里长得一模一样
        assertEquals(PlaceBook.dimId(nether()), PlaceBook.dimId(restored.find("地狱门").place().dimension()));
    }

    @Test
    void emptyTagLoadsAsAnEmptyBookButCorruptDataStaysReadOnly() {
        assertEquals(0, PlaceBook.load(new CompoundTag()).all().size());
        CompoundTag corrupt = new CompoundTag();
        corrupt.putString("places", "not-a-list");
        PlaceBook broken = PlaceBook.load(corrupt);
        assertThrows(IllegalStateException.class, () -> broken.all());
        assertThrows(IllegalStateException.class, () -> broken.save(new CompoundTag()));
    }

    @Test
    void resolvesOnlyOneMatchInTheRightDimension() {
        PlaceBook b = book();
        BlockPos pos = new BlockPos(-7, 64, 11);
        put(b, "储藏箱", "矿物", pos);
        assertEquals(pos, b.resolve("「矿物」", overworld()));
        org.junit.jupiter.api.Assertions.assertThrows(com.dwinovo.numen.script.ApiError.class,
                () -> b.resolve("储藏箱", nether()));
        put(b, "备用箱", "矿物", pos.above());
        org.junit.jupiter.api.Assertions.assertThrows(com.dwinovo.numen.script.ApiError.class,
                () -> b.resolve("矿物", overworld()));
    }

    @Test
    void readsExistingNumenPlacesData() throws Exception {
        CompoundTag saved = net.minecraft.nbt.TagParser.parseTag(
                "{places:[{name:'箱子',tags:['家'],dimension:'minecraft:overworld',x:-5,y:60,z:18,block:'minecraft:chest',note:'旧地点',since:5432L}]}");
        PlaceBook book = PlaceBook.load(saved);
        assertEquals(new BlockPos(-5, 60, 18), book.resolve("家", overworld()));
        assertEquals(5432L, book.find("箱子").place().since());
        assertEquals("旧地点", book.find("箱子").place().note());
    }

    // ==================== 4. 严格解码、跨维度解析与 fail-closed ====================

    private static void assertUnreadable(PlaceBook broken) {
        assertFalse(broken.isDirty(), "unreadable book must not be marked dirty");
        assertThrows(IllegalStateException.class, broken::all);
        assertThrows(IllegalStateException.class, broken::isEmpty);
        assertThrows(IllegalStateException.class, () -> broken.find("x"));
        assertThrows(IllegalStateException.class, broken::allTags);
        assertThrows(IllegalStateException.class,
                () -> broken.remember("x", List.of("t"), overworld(), BlockPos.ZERO, "minecraft:chest", "n"));
        assertThrows(IllegalStateException.class, () -> broken.forget("x", overworld()));
        assertThrows(IllegalStateException.class, broken::clear);
        assertThrows(IllegalStateException.class, () -> broken.resolve("x", overworld()));
        assertThrows(IllegalStateException.class,
                () -> broken.renderMiss("x", new PlaceBook.Match(null, List.of())));
        assertThrows(IllegalStateException.class, () -> broken.save(new CompoundTag()));
        assertFalse(broken.isDirty(), "rejected calls must never mark unreadable book dirty");
    }

    private static CompoundTag validPlaceTag(String name, String dimension, int x, int y, int z) {
        CompoundTag entry = new CompoundTag();
        entry.putString("name", name);
        entry.putString("dimension", dimension);
        entry.putInt("x", x);
        entry.putInt("y", y);
        entry.putInt("z", z);
        return entry;
    }

    private static CompoundTag wrapPlaces(CompoundTag... entries) {
        ListTag list = new ListTag();
        for (CompoundTag entry : entries) {
            list.add(entry);
        }
        CompoundTag root = new CompoundTag();
        root.put("places", list);
        return root;
    }

    private static String sha256(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
    }

    private static DimensionDataStorage storageAt(Path dataDir) {
        return new DimensionDataStorage(dataDir.toFile(), DataFixers.getDataFixer());
    }

    @Test
    void emptyPlacesListAndMissingOptionalFieldsLoadWithDefaults() throws Exception {
        PlaceBook empty = PlaceBook.load(TagParser.parseTag("{places:[]}"));
        assertTrue(empty.isEmpty());
        assertNotNull(put(empty, "新点", "常用", new BlockPos(1, 2, 3)));

        CompoundTag legacy = TagParser.parseTag(
                "{places:[{name:'老箱子',dimension:'minecraft:overworld',x:1,y:64,z:-2}]}");
        PlaceBook loaded = PlaceBook.load(legacy);
        PlaceBook.Place p = loaded.find("老箱子").place();
        assertNotNull(p);
        assertTrue(p.tags().isEmpty());
        assertEquals("", p.block());
        assertEquals("", p.note());
        assertEquals(0L, p.since());

        CompoundTag withEmptyTags = TagParser.parseTag(
                "{places:[{name:'空标签',tags:[],dimension:'minecraft:overworld',x:4,y:5,z:6}]}");
        PlaceBook.Place p2 = PlaceBook.load(withEmptyTags).find("空标签").place();
        assertNotNull(p2);
        assertTrue(p2.tags().isEmpty());
    }

    @Test
    void resolvePrefersExactNameInCurrentDimensionAndRejectsOtherDimensionMatches() {
        PlaceBook b = book();
        BlockPos overworldPos = new BlockPos(10, 64, 10);
        BlockPos netherPos = new BlockPos(2, 64, 2);
        put(b, "仓库", "主世界", overworldPos);
        b.remember("仓库", List.of("下界"), nether(), netherPos, "minecraft:chest", "");

        assertEquals(overworldPos, b.resolve("仓库", overworld()));
        assertEquals(netherPos, b.resolve("仓库", nether()));
        assertEquals(2, b.find("仓库").candidates().size(), "find remains globally ambiguous");

        b.remember("地狱堡垒", List.of("刷怪"), nether(), new BlockPos(50, 70, 50), "minecraft:nether_bricks", "");
        ApiError singleOther = assertThrows(ApiError.class, () -> b.resolve("地狱堡垒", overworld()));
        assertTrue(singleOther.getMessage().contains("is in minecraft:the_nether"));
        assertTrue(singleOther.getMessage().contains("you are in minecraft:overworld"));

        b.remember("中转站", List.of(), nether(), new BlockPos(1, 2, 3), "minecraft:obsidian", "");
        b.remember("中转站", List.of(), end(), new BlockPos(4, 5, 6), "minecraft:end_stone", "");
        ApiError multiOther = assertThrows(ApiError.class, () -> b.resolve("中转站", overworld()));
        assertTrue(multiOther.getMessage().contains("exists in other dimensions"));
        assertTrue(multiOther.getMessage().contains("minecraft:overworld"));

        // 外维度精确名必须优先于当前维度的标签弱匹配，且以跨维度错误拒绝。
        put(b, "家里储藏", "金库", new BlockPos(8, 64, 8));
        b.remember("金库", List.of(), nether(), new BlockPos(9, 64, 9), "minecraft:chest", "");
        ApiError exactOtherOverTag = assertThrows(ApiError.class, () -> b.resolve("金库", overworld()));
        assertTrue(exactOtherOverTag.getMessage().contains("is in minecraft:the_nether"));

        // 本地无匹配时，异维度唯一模糊/标签匹配仍报跨维度失败。
        b.remember("末影龙祭坛", List.of("boss"), end(), new BlockPos(0, 64, 0), "minecraft:bedrock", "");
        ApiError fuzzyOther = assertThrows(ApiError.class, () -> b.resolve("末影龙", overworld()));
        assertTrue(fuzzyOther.getMessage().contains("is in minecraft:the_end"));

        // 空或纯引号查询必须报未找到。
        ApiError blank = assertThrows(ApiError.class, () -> b.resolve("「」", overworld()));
        assertTrue(blank.getMessage().contains("Several places match"));
        ApiError emptyBlank = assertThrows(ApiError.class, () -> book().resolve("「」", overworld()));
        assertTrue(emptyBlank.getMessage().contains("empty"));
    }

    @Test
    void updatingSameNameInOneDimensionLeavesTheOtherUntouched() {
        PlaceBook b = book();
        PlaceBook.Place owFirst = b.remember("仓库", List.of("主世界", "矿石"), overworld(),
                new BlockPos(1, 64, 1), "minecraft:chest", "主世界备注");
        PlaceBook.Place neFirst = b.remember("仓库", List.of("下界", "石英"), nether(),
                new BlockPos(2, 65, 2), "minecraft:barrel", "下界备注");

        PlaceBook.Place owUpdated = b.remember("仓库", List.of("常用"), overworld(),
                new BlockPos(10, 70, 10), "minecraft:trapped_chest", "新主世界备注");
        assertEquals(new BlockPos(10, 70, 10), owUpdated.pos());
        assertEquals(List.of("主世界", "矿石", "常用"), owUpdated.tags());
        assertEquals("新主世界备注", owUpdated.note());
        assertEquals(owFirst.since(), owUpdated.since());

        PlaceBook.Place neAfter = b.all().stream()
                .filter(p -> p.dimension().equals(nether()))
                .findFirst().orElseThrow();
        assertEquals(new BlockPos(2, 65, 2), neAfter.pos());
        assertEquals(List.of("下界", "石英"), neAfter.tags());
        assertEquals("minecraft:barrel", neAfter.block());
        assertEquals("下界备注", neAfter.note());
        assertEquals(neFirst.since(), neAfter.since());
    }

    @Test
    void duplicateExactNamesInSameDimensionAreAmbiguousAndRefuseForget() {
        CompoundTag saved = wrapPlaces(
                validPlaceTag("仓库", "minecraft:overworld", 1, 64, 1),
                validPlaceTag("仓 库", "minecraft:overworld", 9, 64, 9));
        PlaceBook loaded = PlaceBook.load(saved);

        ApiError err = assertThrows(ApiError.class, () -> loaded.resolve("仓库", overworld()));
        assertTrue(err.getMessage().contains("Several places match"));
        assertTrue(err.getMessage().contains("@1,64,1"));
        assertTrue(err.getMessage().contains("@9,64,9"));

        assertFalse(loaded.forget("仓库", overworld()));
        assertEquals(2, loaded.all().size());
    }

    @Test
    void forgetRejectsFuzzyTermsNoteBlockIdQuotesAndThirdDimension() {
        PlaceBook b = book();
        b.remember("床边宝箱", List.of("存储"), overworld(),
                new BlockPos(3, 64, 4), "minecraft:chest", "钻石备存");

        assertFalse(b.forget("床边", overworld()));
        assertFalse(b.forget("钻石备存", overworld()));
        assertFalse(b.forget("minecraft:chest", overworld()));
        assertFalse(b.forget("「」", overworld()));
        assertFalse(b.forget("   ", overworld()));
        assertFalse(b.forget("床边宝箱", end()));
        assertEquals(1, b.all().size());

        assertTrue(b.forget("床边宝箱", overworld()));
        assertTrue(b.isEmpty());
    }

    @Test
    void invalidPlacesContainerAndMissingPlacesKeyAreReadOnly() {
        CompoundTag intPlaces = new CompoundTag();
        intPlaces.putInt("places", 123);
        assertUnreadable(PlaceBook.load(intPlaces));

        CompoundTag compoundPlaces = new CompoundTag();
        compoundPlaces.put("places", new CompoundTag());
        assertUnreadable(PlaceBook.load(compoundPlaces));

        ListTag stringList = new ListTag();
        stringList.add(StringTag.valueOf("not-a-compound"));
        CompoundTag wrongElemList = new CompoundTag();
        wrongElemList.put("places", stringList);
        assertUnreadable(PlaceBook.load(wrongElemList));

        CompoundTag missingPlaces = new CompoundTag();
        missingPlaces.putInt("other", 1);
        assertUnreadable(PlaceBook.load(missingPlaces));
    }

    @Test
    void mixedGoodAndBadEntriesLockTheWholeBookReadOnly() {
        CompoundTag good = validPlaceTag("好地点", "minecraft:overworld", 1, 64, 1);
        CompoundTag bad = new CompoundTag();
        bad.putString("name", "坏地点");
        bad.putInt("x", 2);
        bad.putInt("y", 64);
        bad.putInt("z", 2);

        PlaceBook loaded = PlaceBook.load(wrapPlaces(good, bad));
        assertUnreadable(loaded);
    }

    @Test
    void invalidOptionalFieldTypesAreRejectedWithoutSilentCoercion() {
        CompoundTag badTagsString = validPlaceTag("a", "minecraft:overworld", 0, 64, 0);
        badTagsString.putString("tags", "home");
        assertUnreadable(PlaceBook.load(wrapPlaces(badTagsString)));

        ListTag intTags = new ListTag();
        intTags.add(IntTag.valueOf(1));
        CompoundTag badTagsElems = validPlaceTag("a", "minecraft:overworld", 0, 64, 0);
        badTagsElems.put("tags", intTags);
        assertUnreadable(PlaceBook.load(wrapPlaces(badTagsElems)));

        CompoundTag badBlock = validPlaceTag("a", "minecraft:overworld", 0, 64, 0);
        badBlock.putInt("block", 42);
        assertUnreadable(PlaceBook.load(wrapPlaces(badBlock)));

        CompoundTag badNote = validPlaceTag("a", "minecraft:overworld", 0, 64, 0);
        badNote.put("note", new CompoundTag());
        assertUnreadable(PlaceBook.load(wrapPlaces(badNote)));

        for (Tag badSince : List.of(
                DoubleTag.valueOf(12.5d),
                FloatTag.valueOf(12.5f),
                StringTag.valueOf("5432"),
                new ListTag(),
                new CompoundTag())) {
            CompoundTag entry = validPlaceTag("a", "minecraft:overworld", 0, 64, 0);
            entry.put("since", badSince);
            assertUnreadable(PlaceBook.load(wrapPlaces(entry)));
        }
    }

    @Test
    void validIntegerSinceTagsAreAccepted() {
        List<Tag> validValues = List.of(
                ByteTag.valueOf((byte) 7),
                ShortTag.valueOf((short) 1200),
                IntTag.valueOf(50000),
                LongTag.valueOf(9_000_000_000L));
        List<Long> expected = List.of(7L, 1200L, 50000L, 9_000_000_000L);
        for (int i = 0; i < validValues.size(); i++) {
            CompoundTag entry = validPlaceTag("p" + i, "minecraft:overworld", i, 64, 0);
            entry.put("since", validValues.get(i));
            PlaceBook.Place p = PlaceBook.load(wrapPlaces(entry)).find("p" + i).place();
            assertNotNull(p);
            assertEquals(expected.get(i), p.since());
        }
    }

    @Test
    void corruptDatBytesStayUntouchedAndReadOnly(@TempDir Path tempDir) throws IOException {
        Path dataFile = tempDir.resolve("numen_places.dat");
        byte[] original = new byte[] {0x01, 0x02, (byte) 0xFF, 0x42, 0x13};
        Files.write(dataFile, original);
        String originalHash = sha256(original);

        DimensionDataStorage storage = storageAt(tempDir);
        PlaceBook loaded = PlaceBook.getOrCreate(storage, dataFile);
        assertUnreadable(loaded);
        storage.save();

        byte[] after = Files.readAllBytes(dataFile);
        assertArrayEquals(original, after);
        assertEquals(originalHash, sha256(after));
    }

    @Test
    void emptyDatFileStaysUntouchedAndReadOnly(@TempDir Path tempDir) throws IOException {
        Path dataFile = tempDir.resolve("numen_places.dat");
        Files.write(dataFile, new byte[0]);
        String originalHash = sha256(new byte[0]);

        DimensionDataStorage storage = storageAt(tempDir);
        PlaceBook loaded = PlaceBook.getOrCreate(storage, dataFile);
        assertUnreadable(loaded);
        storage.save();

        byte[] after = Files.readAllBytes(dataFile);
        assertEquals(0, after.length);
        assertEquals(originalHash, sha256(after));
    }

    @Test
    void validGzipWithInvalidInnerNbtStaysUntouchedAndReadOnly(@TempDir Path tempDir) throws IOException {
        Path dataFile = tempDir.resolve("numen_places.dat");
        CompoundTag inner = new CompoundTag();
        inner.putString("places", "corrupt");
        CompoundTag root = new CompoundTag();
        root.put("data", inner);
        root.putInt("DataVersion", SharedConstants.getCurrentVersion().getDataVersion().getVersion());
        NbtIo.writeCompressed(root, dataFile.toFile());

        byte[] original = Files.readAllBytes(dataFile);
        String originalHash = sha256(original);

        DimensionDataStorage storage = storageAt(tempDir);
        PlaceBook loaded = PlaceBook.getOrCreate(storage, dataFile);
        assertUnreadable(loaded);
        storage.save();

        byte[] after = Files.readAllBytes(dataFile);
        assertArrayEquals(original, after);
        assertEquals(originalHash, sha256(after));
    }

    private static void assertBadWrapperPreserved(Path dir, CompoundTag root) throws IOException {
        Path file = dir.resolve("numen_places.dat");
        root.putInt("DataVersion", SharedConstants.getCurrentVersion().getDataVersion().getVersion());
        NbtIo.writeCompressed(root, file.toFile());
        byte[] before = Files.readAllBytes(file);
        DimensionDataStorage storage = storageAt(dir);
        assertUnreadable(PlaceBook.getOrCreate(storage, file));
        storage.save();
        assertArrayEquals(before, Files.readAllBytes(file));
        assertUnreadable(PlaceBook.getOrCreate(storageAt(dir), file));
    }

    @Test
    void missingOuterDataLocksPlaceBook(@TempDir Path dir) throws IOException {
        assertBadWrapperPreserved(dir, wrapPlaces(validPlaceTag("home", "minecraft:overworld", 1, 64, 3)));
    }

    @Test
    void wrongOuterDataTypeLocksPlaceBook(@TempDir Path dir) throws IOException {
        CompoundTag root = new CompoundTag();
        root.putString("data", "not a compound");
        assertBadWrapperPreserved(dir, root);
    }

    @Test
    void emptyLegacyDataCompoundIsWritable(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("numen_places.dat");
        CompoundTag root = new CompoundTag();
        root.putInt("DataVersion", SharedConstants.getCurrentVersion().getDataVersion().getVersion());
        root.put("data", new CompoundTag());
        NbtIo.writeCompressed(root, file.toFile());
        DimensionDataStorage storage = storageAt(dir);
        PlaceBook book = PlaceBook.getOrCreate(storage, file);
        assertTrue(book.isEmpty());
        put(book, "home", "base", BlockPos.ZERO);
        storage.save();
        assertEquals(BlockPos.ZERO, PlaceBook.getOrCreate(storageAt(dir), file).resolve("home", overworld()));
    }

    @Test
    void directoryAtDatPathLocksReadOnly(@TempDir Path tempDir) throws IOException {
        Path dataFile = tempDir.resolve("numen_places.dat");
        Files.createDirectory(dataFile);

        DimensionDataStorage storage = storageAt(tempDir);
        PlaceBook loaded = PlaceBook.getOrCreate(storage, dataFile);
        assertUnreadable(loaded);
        storage.save();

        assertTrue(Files.isDirectory(dataFile));
        try (Stream<Path> entries = Files.list(dataFile)) {
            assertEquals(0L, entries.count());
        }
    }

    @Test
    void missingDatFileCreatesWritableEmptyBook(@TempDir Path tempDir) {
        Path dataFile = tempDir.resolve("numen_places.dat");
        DimensionDataStorage storage = storageAt(tempDir);
        PlaceBook created = PlaceBook.getOrCreate(storage, dataFile);
        assertTrue(created.isEmpty());
        assertFalse(created.isDirty());
        assertNotNull(put(created, "家", "常用", new BlockPos(0, 64, 0)));
        assertTrue(created.isDirty());
    }

    @Test
    void unreadableBookRejectsEveryEntryPointAndNeverTurnsDirty() {
        CompoundTag bad = new CompoundTag();
        bad.putString("places", "invalid");
        assertUnreadable(PlaceBook.load(bad));
    }

    @Test
    void dimensionDataStorageRoundTripsPlaces(@TempDir Path tempDir) {
        Path dataFile = tempDir.resolve("numen_places.dat");
        DimensionDataStorage writer = storageAt(tempDir);
        PlaceBook out = PlaceBook.getOrCreate(writer, dataFile);
        out.remember("主城仓库", List.of("矿石", "常用"), overworld(),
                new BlockPos(12, 64, -34), "minecraft:chest", "一楼");
        out.remember("地狱门", List.of("传送"), nether(),
                new BlockPos(-5, 70, 8), "minecraft:obsidian", "回主世界");
        writer.save();

        DimensionDataStorage reader = storageAt(tempDir);
        PlaceBook in = PlaceBook.getOrCreate(reader, dataFile);
        assertEquals(2, in.all().size());
        assertEquals(new BlockPos(12, 64, -34), in.resolve("主城仓库", overworld()));
        assertEquals(List.of("矿石", "常用"), in.find("主城仓库").place().tags());
        assertEquals("一楼", in.find("主城仓库").place().note());
        assertEquals(new BlockPos(-5, 70, 8), in.resolve("地狱门", nether()));
        assertEquals("回主世界", in.find("地狱门").place().note());
    }

    @Test
    void enforcesSizeBoundariesForNameTagsTagAndNote() {
        PlaceBook b = book();
        String name48 = "a".repeat(PlaceBook.MAX_NAME_CHARS);
        String name49 = "b".repeat(PlaceBook.MAX_NAME_CHARS + 1);
        String tag16 = "t".repeat(PlaceBook.MAX_TAG_CHARS);
        String tag17 = "u".repeat(PlaceBook.MAX_TAG_CHARS + 1);
        String note120 = "n".repeat(PlaceBook.MAX_NOTE_CHARS);
        String note121 = "m".repeat(PlaceBook.MAX_NOTE_CHARS + 1);

        PlaceBook.Place exact = b.remember(name48, List.of(tag16), overworld(),
                new BlockPos(1, 64, 1), "minecraft:chest", note120);
        assertEquals(PlaceBook.MAX_NAME_CHARS, exact.name().length());
        assertEquals(PlaceBook.MAX_TAG_CHARS, exact.tags().get(0).length());
        assertEquals(PlaceBook.MAX_NOTE_CHARS, exact.note().length());

        PlaceBook.Place over = b.remember(name49, List.of(tag17), overworld(),
                new BlockPos(2, 64, 2), "minecraft:chest", note121);
        assertEquals(PlaceBook.MAX_NAME_CHARS, over.name().length());
        assertEquals("b".repeat(PlaceBook.MAX_NAME_CHARS), over.name());
        assertEquals(PlaceBook.MAX_TAG_CHARS, over.tags().get(0).length());
        assertEquals("u".repeat(PlaceBook.MAX_TAG_CHARS), over.tags().get(0));
        assertEquals(PlaceBook.MAX_NOTE_CHARS, over.note().length());
        assertEquals("m".repeat(PlaceBook.MAX_NOTE_CHARS), over.note());

        List<String> twelveTags = new ArrayList<>();
        List<String> thirteenTags = new ArrayList<>();
        for (int i = 0; i < PlaceBook.MAX_TAGS; i++) {
            twelveTags.add("k" + i);
            thirteenTags.add("k" + i);
        }
        thirteenTags.add("extra");
        PlaceBook.Place t12 = b.remember("十二标签", twelveTags, overworld(),
                new BlockPos(3, 64, 3), "minecraft:chest", "");
        assertEquals(PlaceBook.MAX_TAGS, t12.tags().size());
        PlaceBook.Place t13 = b.remember("十三标签", thirteenTags, overworld(),
                new BlockPos(4, 64, 4), "minecraft:chest", "");
        assertEquals(PlaceBook.MAX_TAGS, t13.tags().size());
        assertFalse(t13.tags().contains("extra"));

        List<String> tenTags = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            tenTags.add("m" + i);
        }
        b.remember("合并上限", tenTags, overworld(), new BlockPos(5, 64, 5), "minecraft:chest", "");
        PlaceBook.Place merged = b.remember("合并上限", List.of("n1", "n2", "n3", "n4", "n5"), overworld(),
                new BlockPos(5, 64, 5), "minecraft:chest", "");
        assertEquals(PlaceBook.MAX_TAGS, merged.tags().size());
        assertEquals("n1", merged.tags().get(10));
        assertEquals("n2", merged.tags().get(11));
    }

    @Test
    void ownersInOneWorldDoNotShareCoordinates(@TempDir Path dir) {
        var storage = storageAt(dir);
        Path first = dir.resolve("numen_places_" + java.util.UUID.randomUUID() + ".dat");
        Path second = dir.resolve("numen_places_" + java.util.UUID.randomUUID() + ".dat");
        PlaceBook.getOrCreate(storage, first).remember("home", List.of(), overworld(), BlockPos.ZERO, "", "");
        assertTrue(PlaceBook.getOrCreate(storage, second).all().isEmpty());
        storage.save();
        assertEquals(BlockPos.ZERO, PlaceBook.getOrCreate(storageAt(dir), first).resolve("home", overworld()));
        assertTrue(PlaceBook.getOrCreate(storageAt(dir), second).all().isEmpty());
    }
}
