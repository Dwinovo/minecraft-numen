package com.dwinovo.numen.api.library;

import com.dwinovo.numen.api.agent.scope.Handle;
import com.dwinovo.numen.api.agent.skill.SkillRegistry;
import com.dwinovo.numen.api.home.Home;
import com.dwinovo.numen.api.persona.PersonaLibrary;
import com.dwinovo.numen.api.store.Io;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 一种库里有插件 jar 里自带的({@link Shipped},布局 {@code <库>/<名字>},留在 jar 里读)和主人自己文件夹里的({@link Shelf},同一布局)。
 * 自带的冠着来源({@code tlm:maid-keeping}),和主人自己同名的互不相干;没加载的带着原因列出来;写和删只动主人自己的。
 */
class LibraryTest {

    private static final LibraryKind PERSONA = PersonaLibrary.KIND;
    private static final LibraryKind SKILLS = SkillRegistry.KIND;

    @TempDir
    Path dir;

    private final List<Handle> bundles = new ArrayList<>();
    /** 这一例登记的来源;别处登记的不算数。 */
    private final Set<String> sources = new java.util.HashSet<>();

    @AfterEach
    void unbundle() {
        bundles.forEach(Handle::close);
    }

    private Home home(String name) {
        return new Home(dir.resolve(name), Io.direct(e -> {
            throw e;
        }));
    }

    private Library library(LibraryKind kind, Switches switches) {
        return new Library(new Shelf(kind, home("own")), sources::contains, switches);
    }

    private Library library(LibraryKind kind) {
        return library(kind, Switches.inMemory());
    }

    private void put(String path, String text) throws IOException {
        Path file = dir.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }

    private static String skill(String name, String description) {
        return "---\nname: " + name + "\ndescription: " + description + "\n---\n\n# " + name + "\n";
    }

    /** 把 {@code dir/jar-<source>} 当作这个来源的 {@code numen/} 目录登记上。 */
    private Handle ship(String source) {
        sources.add(source);
        Handle handle = Shipped.bundle(source, dir.resolve("jar-" + source)).orElseThrow();
        bundles.add(handle);
        return handle;
    }

    /** 这个来源带来的那一条。 */
    private static EntryId from(String source, String name) {
        return EntryId.parse(source + ":" + name);
    }

    private static List<String> ids(Library library) {
        return library.entries().stream().map(e -> e.id().toString()).toList();
    }

    @Test
    void aShelfReadsNameByNameAndIgnoresWhatIsNotAnEntry() throws IOException {
        put("own/persona/小焰.md", "傲娇");
        put("own/persona/小焰.md.new", "新版");
        put("own/persona/note.txt", "不是人设");
        put("own/persona/.hidden.md", "点开头的");
        put("own/persona/folder/x.md", "多套了一层的不是条目");

        Shelf shelf = new Shelf(PERSONA, home("own"));

        assertEquals(List.of(EntryId.own("小焰")), shelf.items().stream().map(Shelf.Item::id).toList());
        assertEquals("傲娇", shelf.get(EntryId.own("小焰")).text());
        assertEquals("小焰", EntryId.own("小焰").toString());
        assertEquals(EntryId.own("小焰"), EntryId.parse("小焰"));
        assertEquals("tlm:小焰", EntryId.parse("tlm:小焰").toString());
        assertNull(EntryId.parse("a:b:c"));
    }

    @Test
    void writingChangesTheTableAtOnceAndLandsOnDisk() throws IOException {
        Shelf shelf = new Shelf(PERSONA, home("own"));
        long before = shelf.version();

        shelf.write(EntryId.own("甲"), "一");

        assertEquals("一", shelf.get(EntryId.own("甲")).text());
        assertEquals("一", Files.readString(dir.resolve("own/persona/甲.md")));
        assertTrue(shelf.version() > before);

        shelf.delete(EntryId.own("甲"));
        assertNull(shelf.get(EntryId.own("甲")));
        assertFalse(Files.exists(dir.resolve("own/persona/甲.md")));
        shelf.delete(EntryId.own("甲"));   // 没有这一条是什么也不做
    }

    @Test
    void handEditsOnDiskAreReadOnlyAfterAReload() throws IOException {
        Shelf shelf = new Shelf(PERSONA, home("own"));
        shelf.write(EntryId.own("甲"), "一");

        Files.writeString(dir.resolve("own/persona/甲.md"), "手改的");
        assertEquals("一", shelf.get(EntryId.own("甲")).text());
        shelf.reload();
        assertEquals("手改的", shelf.get(EntryId.own("甲")).text());
    }

    @Test
    void namesThatCouldEscapeTheirDirectoryAreNotNames() {
        for (String bad : new String[] {"", " ", ".x", "a/b", "a\\b", "a:b", "..", "a*"}) {
            assertFalse(EntryId.segment(bad), bad);
        }
        assertThrows(IllegalArgumentException.class, () -> EntryId.own("../etc"));
        assertEquals("名字", EntryId.clean("  名:字/ ", "x"));
        assertEquals("x", EntryId.clean("///", "x"));
        assertEquals("a", EntryId.clean("..a", "x"));
    }

    @Test
    void anOwnFileCannotBeWrittenUnderAPluginsName() {
        Shelf shelf = new Shelf(PERSONA, home("own"));

        assertThrows(IllegalArgumentException.class, () -> shelf.write(from("tlm", "甲"), "一"));
    }

    @Test
    void theSwitchesAreTheOwnersOwnAndAFlippedOffEntryIsStillThereButNotInUse() throws IOException {
        put("jar-gt_switch/persona/小焰.md", "自带的");
        ship("gt_switch");
        Library library = library(PERSONA);
        Library theirs = library(PERSONA);

        library.setEnabled(from("gt_switch", "小焰"), false);

        assertNull(library.find(from("gt_switch", "小焰")));
        assertFalse(library.findAny(from("gt_switch", "小焰")).enabled());
        assertTrue(library.active().isEmpty());
        assertEquals(1, library.entries().size(), "列表里还在,可以再打开");
        assertEquals(1, theirs.active().size(), "别人的开关不受影响");
        library.setEnabled(from("gt_switch", "小焰"), true);
        assertEquals(1, library.active().size());
    }

    @Test
    void theLibraryVersionMovesWhenEitherSideDoesAndNotWithASwitch() throws IOException {
        Library library = library(PERSONA);
        long start = library.version();

        library.setEnabled(EntryId.own("小焰"), false);
        assertEquals(start, library.version(), "开关不动内容");
        library.write(EntryId.own("甲"), "一");
        long written = library.version();
        assertNotEquals(start, written);
        put("jar-gt_version/persona/小焰.md", "自带的");
        ship("gt_version");
        assertNotEquals(written, library.version(), "来源登记上了");
    }

    @Test
    void theFingerprintOfAFileIsItsContentNotItsName() {
        assertEquals(Fingerprint.of("abc"), Fingerprint.of("abc".getBytes(StandardCharsets.UTF_8)));
        assertNotEquals(Fingerprint.of("abc"), Fingerprint.of("abd"));
        assertEquals(12, Fingerprint.of("abc").length());
    }

    @Test
    void ownEntriesAreListedFirstAndWritesLandInTheOwnersFolder() throws IOException {
        put("jar-gt_both/persona/b.md", "自带的");
        ship("gt_both");
        put("own/persona/c.md", "我的");
        Library library = library(PERSONA);

        library.write(EntryId.own("a"), "新写的");

        assertEquals(List.of("a", "c", "gt_both:b"), ids(library));
        assertEquals("gt_both:b", library.find(from("gt_both", "b")).fullName());
        assertEquals("a", library.find(EntryId.own("a")).fullName());
        assertEquals("新写的", Files.readString(dir.resolve("own/persona/a.md")));
        assertFalse(Files.exists(dir.resolve("own/persona/b.md")), "自带的不复制到主人的文件夹里");
    }

    @Test
    void theSameNameFromTheOwnerAndFromPluginsAreSeparateEntries() throws IOException {
        put("jar-gt_first/persona/小焰.md", "先来的");
        put("jar-gt_second/persona/小焰.md", "后到的");
        ship("gt_first");
        ship("gt_second");
        Library library = library(PERSONA);

        library.write(EntryId.own("小焰"), "我的");

        assertEquals(List.of("小焰", "gt_first:小焰", "gt_second:小焰"), ids(library));
        assertEquals("我的", library.find(EntryId.own("小焰")).text());
        assertEquals("先来的", library.find(from("gt_first", "小焰")).text());
        assertEquals("后到的", library.find(from("gt_second", "小焰")).text());
        assertTrue(library.notLoaded().isEmpty());

        assertNull(library.delete(EntryId.own("小焰")));
        assertEquals(List.of("gt_first:小焰", "gt_second:小焰"), ids(library));
    }

    @Test
    void whatAPluginBringsCannotBeChangedOrDeleted() throws IOException {
        put("jar-gt_keep/persona/小焰.md", "自带的");
        ship("gt_keep");
        Library library = library(PERSONA);
        EntryId id = from("gt_keep", "小焰");

        assertEquals(Library.READ_ONLY, library.delete(id));
        assertThrows(IllegalArgumentException.class, () -> library.write(id, "改过的"));
        assertEquals("no such entry", library.delete(EntryId.own("小焰")));
        assertEquals("自带的", library.find(id).text());
    }

    @Test
    void aFreshNameAvoidsTheOwnersOwnNamesOnly() throws IOException {
        put("jar-gt_unique/persona/甲_2.md", "自带的");
        ship("gt_unique");
        Library library = library(PERSONA);
        library.write(EntryId.own("甲"), "一");

        assertEquals(EntryId.own("乙"), library.unique("乙"));
        assertEquals(EntryId.own("甲_2"), library.unique("甲"));
    }

    @Test
    void aCopiedPersonaIsTheOwnersAndTheBundledOneStays() throws IOException {
        put("jar-gt_copy/persona/小焰.md", "自带的");
        ship("gt_copy");
        Library library = library(PERSONA);

        assertNull(library.copy(from("gt_copy", "小焰")));
        library.write(EntryId.own("小焰"), "改过的");

        assertEquals(List.of("小焰", "gt_copy:小焰"), ids(library));
        assertEquals("自带的", library.find(from("gt_copy", "小焰")).text());
        assertEquals("改过的", library.find(EntryId.own("小焰")).text());
    }

    @Test
    void twoSkillsInOneFolderCalledTheSameAreADuplicateAndOneFromAPluginIsNot() throws IOException {
        put("jar-gt_called/skills/design/SKILL.md", skill("building", "bundled"));
        ship("gt_called");
        put("own/skills/first/SKILL.md", skill("building", "one"));
        put("own/skills/second/SKILL.md", skill("building", "two"));
        Library library = library(SKILLS);

        assertEquals(List.of("first", "gt_called:design"), ids(library));
        assertEquals("gt_called:building", library.find(from("gt_called", "design")).fullName());
        assertEquals(List.of(new NotLoaded("second", null, NotLoaded.Reason.DUPLICATE, "building",
                dir.resolve("own/skills/second").toString())), library.notLoaded());

        assertNull(library.delete(EntryId.own("first")));
        assertEquals(List.of("second", "gt_called:design"), ids(library), "占着名字的删掉,另一条就加载了");
        assertTrue(library.notLoaded().isEmpty());
    }

    @Test
    void aFolderNamedDifferentlyFromTheSkillStillLoads() throws IOException {
        put("own/skills/folder/SKILL.md", skill("another-name", "d"));

        assertEquals(List.of("folder"), ids(library(SKILLS)));
    }

    @Test
    void everyReasonIsReportedAndOneBrokenEntryDoesNotTakeTheOthersDown() throws IOException {
        put("own/skills/good/SKILL.md", skill("good", "d"));
        put("own/skills/no-marker/readme.md", "x");
        put("own/skills/no-name/SKILL.md", "---\ndescription: d\n---\n\nbody\n");
        put("own/skills/no-description/SKILL.md", "---\nname: quiet\n---\n\nbody\n");
        Files.createDirectories(dir.resolve("own/skills/unreadable"));
        Files.write(dir.resolve("own/skills/unreadable/SKILL.md"), new byte[] {(byte) 0xC3, (byte) 0x28});
        put("jar-gt_reason/skills/oldns/nested/SKILL.md", skill("nested", "d"));
        put("jar-gt_reason/skills/fine/SKILL.md", skill("fine", "d"));
        ship("gt_reason");

        Library library = library(SKILLS);

        assertEquals(List.of("good", "gt_reason:fine"), ids(library));
        assertEquals(Map.of(
                        "no-marker", NotLoaded.Reason.NO_MARKER,
                        "no-name", NotLoaded.Reason.NO_NAME,
                        "no-description", NotLoaded.Reason.NO_DESCRIPTION,
                        "unreadable", NotLoaded.Reason.UNREADABLE,
                        "oldns/nested", NotLoaded.Reason.MISPLACED),
                library.notLoaded().stream()
                        .collect(java.util.stream.Collectors.toMap(NotLoaded::name, NotLoaded::reason)));
    }

    @Test
    void anOwnBrokenEntryCanStillBeDeleted() throws IOException {
        put("own/skills/no-marker/readme.md", "x");
        Library library = library(SKILLS);

        assertNull(library.delete(EntryId.own("no-marker")));

        assertTrue(library.notLoaded().isEmpty());
        assertFalse(Files.exists(dir.resolve("own/skills/no-marker")));
    }

    @Test
    void aWithdrawnSourceDisappearsFromALibraryThatIsAlreadyOpen() throws IOException {
        put("jar-gt_reload/persona/小焰.md", "自带的");
        Handle handle = ship("gt_reload");
        Library library = library(PERSONA);
        assertEquals(List.of("gt_reload:小焰"), ids(library));

        handle.close();
        assertEquals(List.of(), ids(library));

        put("jar-gt_reload/persona/阿光.md", "新版");
        ship("gt_reload");
        assertEquals(List.of("gt_reload:小焰", "gt_reload:阿光"), ids(library));
    }

    @Test
    void aSkillInsideAZipIsReadWithItsSupportFileAndCanBeCopiedOut() throws IOException {
        Path jar = dir.resolve("plugin.jar");
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(jar))) {
            for (var file : Map.of("numen/skills/mining/SKILL.md", skill("mining", "find ores"),
                    "numen/skills/mining/references/ores.md", "diamonds").entrySet()) {
                out.putNextEntry(new ZipEntry(file.getKey()));
                out.write(file.getValue().getBytes(StandardCharsets.UTF_8));
                out.closeEntry();
            }
        }
        try (FileSystem zip = FileSystems.newFileSystem(URI.create("jar:" + jar.toUri()), Map.of())) {
            sources.add("gt_zip");
            bundles.add(Shipped.bundle("gt_zip", zip.getPath("numen")).orElseThrow());
            Library library = library(SKILLS);
            EntryId mining = from("gt_zip", "mining");
            EntryId mine = EntryId.own("mining");
            SkillRegistry skills = SkillRegistry.of(library, () -> List.of(mining, mine));
            assertEquals("diamonds", skills.readSupportFile("gt_zip:mining", "references/ores.md"));

            assertNull(library.copy(mining));
            assertEquals("you already have an entry of your own with that name", library.copy(mining));
            library.shelf().settled().join();

            assertEquals("diamonds", Files.readString(dir.resolve("own/skills/mining/references/ores.md")));
            assertEquals(List.of("mining", "gt_zip:mining"), skills.available().stream().map(sk -> sk.name()).toList(),
                    "两份都在,她带着哪份就用哪份");
            assertEquals("diamonds", skills.readSupportFile("mining", "references/ores.md"));
            assertEquals("no plugin brings that entry", library.copy(from("gt_zip", "没有")));
            assertEquals("no plugin brings that entry", library.copy(mine));
        }
    }

    @Test
    void aDirectoryEntrysNameAndItsSkillTextAreReadOnceAtTheScanAndThenFromMemory() throws IOException {
        put("own/skills/mining/SKILL.md", skill("挖矿", "找矿与下矿") + "从 Y=-58 往下\n");
        Library library = library(SKILLS);
        EntryId mining = EntryId.own("mining");

        Files.delete(dir.resolve("own/skills/mining/SKILL.md"));   // 扫过之后盘上的文件没了:之后的读只能来自内存

        assertEquals("挖矿", library.findAny(mining).name(), "名字是扫的时候读进内存的那一份");
        SkillRegistry skills = SkillRegistry.of(library, () -> List.of(mining));
        assertTrue(skills.get("挖矿").orElseThrow().content().contains("从 Y=-58 往下"), "技能的正文也是");
    }
}
