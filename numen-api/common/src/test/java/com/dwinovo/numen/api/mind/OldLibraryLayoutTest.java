package com.dwinovo.numen.api.mind;

import com.dwinovo.numen.api.home.Home;
import com.dwinovo.numen.api.library.EntryId;
import com.dwinovo.numen.api.library.Fingerprint;
import com.dwinovo.numen.api.store.Io;
import com.dwinovo.numen.api.store.JsonDoc;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 旧布局({@code <库>/<命名空间>/<名字>},自带内容复制在里面、清单记指纹)搬成现在的({@code <库>/<名字>},只放主人自己的):
 * 没动过的自带内容与 {@code .new} 删掉、指着它们的还指着插件带来的那条,改过的和自己的留下成为自己的,绑定与开关跟着走,删掉过的记成
 * 关掉;中断了接着搬。
 */
class OldLibraryLayoutTest {

    @TempDir
    Path client;

    private final JsonObject files = new JsonObject();

    private Path library(String path) {
        return client.resolve("library").resolve(path);
    }

    private void put(Path file, String text) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }

    private void own(String path, String text) throws IOException {
        put(library(path), text);
    }

    /** 一个旧版本写进去的自带文件:清单记着它写的时候的内容;{@code now} 是盘上现在的,{@code null} 是他删掉了。 */
    private void shipped(String path, String written, String now) throws IOException {
        JsonObject record = new JsonObject();
        record.addProperty("source", "numen");
        record.addProperty("fingerprint", Fingerprint.of(written));
        files.add(path, record);
        if (now != null) {
            own(path, now);
        }
    }

    private void manifest() throws IOException {
        JsonObject root = new JsonObject();
        root.add("files", files);
        own(".shipped.json", root.toString());
    }

    private Home home() {
        return new Home(client, Io.direct(e -> {
            throw e;
        }));
    }

    private ClientPrefs prefs() {
        return new ClientPrefs(home());
    }

    private Path herHome() {
        return client.resolve("companions").resolve(UUID.nameUUIDFromBytes(new byte[] {1}).toString());
    }

    private Bindings binding() {
        return Bindings.read(new JsonDoc(herHome().resolve(Bindings.FILE), Bindings.FORMAT, home().io()).read()
                .orElseThrow());
    }

    @Test
    void untouchedShippedContentGoesAndWhatHeEditedOrWroteStaysFlat() throws IOException {
        shipped("persona/numen/小焰.md", "出厂", "出厂");
        shipped("persona/numen/老墨.md", "出厂", "他改过");
        own("persona/numen/老墨.md.new", "新版");
        own("persona/my/甲.md", "我写的");
        own("persona/friends/乙.md", "别人给的");
        shipped("skills/minecraft/mining/SKILL.md", "矿", "矿");
        shipped("skills/minecraft/mining/references/ores.md", "ores", "ores");
        shipped("skills/minecraft/farming/SKILL.md", "田", "田");
        shipped("skills/minecraft/farming/references/crops.md", "crops", "他改过");
        own("skills/my/fishing/SKILL.md", "鱼");
        manifest();

        OldLibraryLayout.move(client);

        assertEquals(List.of("persona/乙.md", "persona/甲.md", "persona/老墨.md", "skills/farming/SKILL.md",
                "skills/farming/references/crops.md", "skills/fishing/SKILL.md"), onDisk());
        assertEquals("他改过", Files.readString(library("persona/老墨.md")));
    }

    @Test
    void whatPointedAtUntouchedContentStillDoesAndWhatPointedAtHisOwnFollowsIt() throws IOException {
        shipped("persona/numen/小焰.md", "出厂", "他改过");
        shipped("skills/minecraft/mining/SKILL.md", "矿", "矿");
        shipped("skills/minecraft/farming/SKILL.md", "田", "他改过");
        own("skills/my/fishing/SKILL.md", "鱼");
        put(herHome().resolve(Bindings.FILE), "{\"v\":2,\"persona\":\"numen:小焰\","
                + "\"skills\":[\"minecraft:mining\",\"minecraft:farming\",\"my:fishing\"]}");
        manifest();

        OldLibraryLayout.move(client);

        assertEquals(EntryId.own("小焰"), binding().bound(Slot.PERSONA));
        assertEquals(List.of(EntryId.parse("minecraft:mining"), EntryId.own("farming"), EntryId.own("fishing")),
                binding().mounted(Mount.SKILLS));
    }

    @Test
    void theSameNameUnderTwoNamespacesKeepsMineAndTheOtherIsRenamedWithItsBindingAndSwitch() throws IOException {
        own("persona/my/甲.md", "我的");
        own("persona/friends/甲.md", "朋友的");
        put(herHome().resolve(Bindings.FILE), "{\"v\":2,\"persona\":\"friends:甲\"}");
        put(client.resolve("prefs.json"), "{\"v\":1,\"disabled\":{\"persona\":[\"friends:甲\"]}}");
        manifest();

        OldLibraryLayout.move(client);

        assertEquals("我的", Files.readString(library("persona/甲.md")));
        assertEquals("朋友的", Files.readString(library("persona/甲_2.md")));
        assertEquals(EntryId.own("甲_2"), binding().bound(Slot.PERSONA));
        assertFalse(prefs().enabled("persona", EntryId.own("甲_2")));
        assertTrue(prefs().enabled("persona", EntryId.own("甲")));
    }

    @Test
    void aShippedPersonaHeDeletedIsSwitchedOff() throws IOException {
        shipped("persona/numen/小焰.md", "出厂", null);
        shipped("persona/numen/老墨.md", "出厂", "出厂");
        shipped("skills/minecraft/mining/SKILL.md", "矿", null);
        manifest();

        OldLibraryLayout.move(client);

        assertFalse(prefs().enabled("persona", EntryId.parse("numen:小焰")));
        assertTrue(prefs().enabled("persona", EntryId.parse("numen:老墨")));
        assertTrue(prefs().enabled("skills", EntryId.parse("minecraft:mining")), "技能按同伴挂,没有开关");
    }

    @Test
    void anEntryThatCannotMoveStaysAndTheNextStartFinishesTheJob() throws IOException {
        own("persona/my/甲.md", "我的");
        own(".old/skills/my/fishing/SKILL.md", "鱼");
        own("skills", "这里该是个目录");   // 技能没有地方放:这一条搬不成
        manifest();

        OldLibraryLayout.move(client);

        assertEquals("我的", Files.readString(library("persona/甲.md")), "别的照搬");
        assertEquals("鱼", Files.readString(library(".old/skills/my/fishing/SKILL.md")));
        assertTrue(Files.exists(library(".shipped.json")));

        Files.delete(library("skills"));
        OldLibraryLayout.move(client);

        assertEquals(List.of("persona/甲.md", "skills/fishing/SKILL.md"), onDisk());
        assertFalse(Files.exists(library(".old")));
    }

    @Test
    void aBrokenPreferencesFileDoesNotStopTheMove() throws IOException {
        own("persona/my/甲.md", "我的");
        put(client.resolve("prefs.json"), "坏的");
        manifest();

        OldLibraryLayout.move(client);

        assertEquals(List.of("persona/甲.md"), onDisk());
        assertEquals("坏的", Files.readString(client.resolve("prefs.json")));
    }

    @Test
    void aMoveThatWasInterruptedGoesOnWithoutSwitchingOffWhatItHadAlreadyMoved() throws IOException {
        // 停在半路:删掉过的已经记过,改过的自带人设已经搬好,还有一条在旁边没搬
        shipped("persona/numen/小焰.md", "出厂", null);
        shipped("persona/numen/老墨.md", "出厂", null);
        own("persona/老墨.md", "他改过");
        own(".old/persona/my/甲.md", "一");
        JsonObject root = new JsonObject();
        root.add("files", files);
        root.addProperty("deletionsRecorded", true);
        own(".shipped.json", root.toString());

        OldLibraryLayout.move(client);

        assertEquals(List.of("persona/甲.md", "persona/老墨.md"), onDisk());
        assertTrue(prefs().enabled("persona", EntryId.parse("numen:老墨")), "搬走的不当成删掉的");
    }

    @Test
    void aFolderWithoutAManifestIsAlreadyInTheNewLayout() throws IOException {
        own("skills/mine/SKILL.md", "我的");

        OldLibraryLayout.move(client);

        assertEquals(List.of("skills/mine/SKILL.md"), onDisk());
    }

    /** 库目录下的全部文件(相对路径,按字典序)。 */
    private List<String> onDisk() throws IOException {
        Path root = client.resolve("library");
        try (var walk = Files.walk(root)) {
            return walk.filter(Files::isRegularFile)
                    .map(p -> root.relativize(p).toString().replace('\\', '/')).sorted().toList();
        }
    }
}
