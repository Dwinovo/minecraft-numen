package com.dwinovo.numen.api.mind;

import com.dwinovo.numen.api.agent.scope.Handle;
import com.dwinovo.numen.api.agent.llm.ModelCatalog;
import com.dwinovo.numen.api.agent.llm.ProviderLibrary;
import com.dwinovo.numen.api.home.Home;
import com.dwinovo.numen.api.keys.Keychain;
import com.dwinovo.numen.api.keys.Keys;
import com.dwinovo.numen.api.library.EntryId;
import com.dwinovo.numen.api.library.Library;
import com.dwinovo.numen.api.library.LibraryHub;
import com.dwinovo.numen.api.library.LibraryKind;
import com.dwinovo.numen.api.library.Shipped;
import com.dwinovo.numen.api.mcp.client.McpClientConfig;
import com.dwinovo.numen.api.mcp.server.McpMode;
import com.dwinovo.numen.api.persona.PersonaLibrary;
import com.dwinovo.numen.api.store.Io;
import com.dwinovo.numen.api.voice.VoiceProfile;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * JSON 改名只改展示名。人设改名时文件和引用一起变。
 */
class LibraryDeskRenameTest {

    private static final UUID OWNER = UUID.randomUUID();
    /** 这一例里算数的那个插件。 */
    private static final String SOURCE = "gt_desk";

    @TempDir
    Path dir;

    private LibraryHub hub;
    private LibraryDesk desk;

    @BeforeEach
    void open() {
        Io io = Io.direct(e -> {
            throw e;
        });
        ClientPrefs prefs = new ClientPrefs(new Home(dir, io));
        hub = LibraryHub.local(new Home(dir.resolve("library"), io), prefs, SOURCE::equals);
        ProviderLibrary providers = new ProviderLibrary(hub.library(ProviderLibrary.KIND),
                new Keys(new Keychain(new Home(dir.resolve("keys"), io))),
                new ModelCatalog(() -> ""));
        desk = new LibraryDesk(dir, new LibraryDesk.Sources() {
            @Override
            public Library library(LibraryKind kind) {
                return hub.library(kind);
            }

            @Override
            public ProviderLibrary providers() {
                return providers;
            }

            @Override
            public ClientPrefs prefs() {
                return prefs;
            }

            @Override
            public List<LoopHost> brains() {
                return List.of();
            }

            @Override
            public Keychain keys() {
                return null;
            }

            @Override
            public ClientMcp mcp() {
                return null;
            }

            @Override
            public McpMode external() {
                return null;
            }
        }, providers.catalog());
    }

    private static JsonObject json(String text) {
        return JsonParser.parseString(text).getAsJsonObject();
    }

    /** 新建一条,答复里附的 id。 */
    private String create(String kind, JsonObject body) {
        LibraryDesk.Result made = desk.handle(OWNER, kind, LibraryDesk.PUT, body);
        assertNull(made.problem());
        JsonArray rows = JsonParser.parseString(made.entries()).getAsJsonArray();
        return rows.get(rows.size() - 1).getAsJsonObject().get(LibraryDesk.CREATED).getAsString();
    }

    private JsonObject row(String kind, String id) {
        for (JsonElement e : JsonParser.parseString(desk.view(OWNER, kind)).getAsJsonArray()) {
            if (e.getAsJsonObject().get("id").getAsString().equals(id)) {
                return e.getAsJsonObject();
            }
        }
        return null;
    }

    /** 各 JSON 库走一遍:建、关掉、改名;id 不变,名字换了,开关还关着,绑定还解析得到。 */
    private void renameKeepsTheId(String kind, LibraryKind library, JsonObject draft) {
        draft.addProperty("name", "旧名字");
        String id = create(kind, draft);
        assertEquals("旧名字", id);
        hub.library(library).setEnabled(EntryId.parse(id), false);
        EntryId bound = EntryId.parse(id);   // 她的绑定与开关记的就是它

        JsonObject renamed = draft.deepCopy();
        renamed.addProperty("id", id);
        renamed.addProperty("name", "新名字");
        assertNull(desk.handle(OWNER, kind, LibraryDesk.PUT, renamed).problem());

        JsonObject after = row(kind, id);
        assertEquals("新名字", after.get("name").getAsString(), kind + ":名字是内容里的一项");
        assertFalse(after.get("enabled").getAsBoolean(), kind + ":开关记的是 id,改名后还关着");
        assertEquals(1, hub.library(library).entries().size(), kind + ":没有多出一个文件");
        assertEquals("新名字", hub.library(library).findAny(bound).name(),
                kind + ":绑定记的 id 改名后还指着它");
    }

    @Test
    void renamingAPersonaMovesTheFileSwitchAndOnlyItsOwnBindings() throws Exception {
        String id = create(LibraryDesk.PERSONA, json("{\"name\":\"旧名字\",\"text\":\"## 身份\\n傲娇\"}"));
        Library library = hub.library(PersonaLibrary.KIND);
        library.setEnabled(EntryId.own(id), false);
        Path legacy = binding("{\"v\":1,\"persona\":{\"by\":\"owner\",\"id\":\"旧名字\"}}");
        Path latest = binding("{\"v\":2,\"persona\":\"旧名字\",\"voice\":\"旧名字\",\"other\":1}");
        Path plugin = binding("{\"v\":2,\"persona\":\"plugin:旧名字\"}");
        String before = Files.readString(plugin);

        var rename = json("{\"id\":\"旧名字\",\"name\":\"新名字\",\"text\":\"## 身份\\n傲娇\"}");
        assertNull(desk.handle(OWNER, LibraryDesk.PERSONA, LibraryDesk.PUT, rename).problem());
        assertNull(row(LibraryDesk.PERSONA, id));
        var entry = row(LibraryDesk.PERSONA, "新名字");
        assertEquals("新名字", entry.get("name").getAsString());
        assertEquals("## 身份\n傲娇", entry.get("text").getAsString());
        assertFalse(entry.get("enabled").getAsBoolean());
        assertTrue(library.enabled(EntryId.own(id)));
        assertEquals(1, library.entries().size());
        assertFalse(Files.exists(dir.resolve("library/persona/旧名字.md")));
        assertEquals("新名字", json(Files.readString(legacy)).getAsJsonObject("persona").get("id").getAsString());
        assertEquals(json("{\"v\":2,\"persona\":\"新名字\",\"voice\":\"旧名字\",\"other\":1}"), json(Files.readString(latest)));
        assertEquals(before, Files.readString(plugin));
        var personas = new PersonaLibrary(library);
        assertNull(personas.get("新名字"));
        open();
        library = hub.library(PersonaLibrary.KIND);
        assertFalse(library.enabled(EntryId.own("新名字")));
        assertTrue(library.enabled(EntryId.own(id)));
        library.setEnabled(EntryId.own("新名字"), true);
        assertEquals("## 身份\n傲娇", new PersonaLibrary(library).get("新名字").text());
    }

    private Path binding(String json) throws java.io.IOException {
        Path home = Files.createDirectories(dir.resolve("companions").resolve(UUID.randomUUID().toString()));
        return Files.writeString(home.resolve(Bindings.FILE), json);
    }

    @Test
    void renamingAProviderProfileKeepsItsId() {
        renameKeepsTheId(LibraryDesk.PROVIDER, ProviderLibrary.KIND, json("{\"provider\":\"deepseek\",\"model\":\"deepseek-chat\"}"));
    }

    @Test
    void renamingAVoiceKeepsItsId() {
        renameKeepsTheId(LibraryDesk.VOICE, VoiceProfile.KIND, json("{\"backend\":\"openai\",\"voice\":\"alloy\"}"));
    }

    @Test
    void renamingAnMcpServerKeepsItsIdAndConnectingKeepsTheName() {
        renameKeepsTheId(LibraryDesk.MCP_CLIENT, McpClientConfig.KIND, json("{\"type\":\"http\",\"url\":\"http://127.0.0.1:1/mcp\"}"));

        JsonObject off = new JsonObject();
        off.addProperty("id", "旧名字");
        assertNull(desk.handle(OWNER, LibraryDesk.MCP_CLIENT, LibraryDesk.DISCONNECT, off).problem());
        assertEquals("新名字", row(LibraryDesk.MCP_CLIENT, "旧名字").get("name").getAsString(), "连不连写回条目时名字留着");
    }

    @Test
    void anEntryWithoutANameOfItsOwnIsCalledByItsFileName() {
        String id = create(LibraryDesk.PERSONA, json("{\"name\":\"小焰\",\"text\":\"傲娇\"}"));

        assertEquals("傲娇", hub.library(PersonaLibrary.KIND).findAny(EntryId.parse(id)).text(),
                "名字和文件名一样就不写进文件");
        assertEquals("小焰", row(LibraryDesk.PERSONA, id).get("name").getAsString());
    }

    @Test
    void whatAPluginBringsIsReadOnlyAndCopyingItMakesAnEntryOfHisOwn() throws java.io.IOException {
        Path jar = java.nio.file.Files.createDirectories(dir.resolve("jar/persona"));
        java.nio.file.Files.writeString(jar.resolve("小焰.md"), "自带的");
        Handle bundled = Shipped.bundle(SOURCE, dir.resolve("jar")).orElseThrow();
        try {
            String shipped = SOURCE + ":小焰";
            JsonObject target = new JsonObject();
            target.addProperty("id", shipped);
            JsonObject edit = json("{\"name\":\"焰焰\",\"text\":\"改过\"}");
            edit.addProperty("id", shipped);

            assertEquals(SOURCE, row(LibraryDesk.PERSONA, shipped).get("source").getAsString());
            assertEquals(Library.READ_ONLY, desk.handle(OWNER, LibraryDesk.PERSONA, LibraryDesk.PUT, edit).problem());
            assertEquals(Library.READ_ONLY, desk.handle(OWNER, LibraryDesk.PERSONA, LibraryDesk.DELETE, target).problem());

            LibraryDesk.Result copied = desk.handle(OWNER, LibraryDesk.PERSONA, LibraryDesk.COPY, target);
            assertNull(copied.problem());
            JsonArray rows = JsonParser.parseString(copied.entries()).getAsJsonArray();
            assertEquals("小焰", rows.get(rows.size() - 1).getAsJsonObject().get(LibraryDesk.CREATED).getAsString());
            assertFalse(row(LibraryDesk.PERSONA, "小焰").has("source"), "这一条是他自己的");
            assertEquals("自带的", row(LibraryDesk.PERSONA, shipped).get("text").getAsString(), "自带的那条还在");
        } finally {
            bundled.close();
        }
    }

    @Test
    void aLibraryChosenPerCompanionHasNoPlayerSwitch() throws java.io.IOException {
        Path skill = java.nio.file.Files.createDirectories(dir.resolve("library/skills/masonry"));
        java.nio.file.Files.writeString(skill.resolve("SKILL.md"), """
                ---
                name: masonry
                description: 砌墙
                ---

                # 砌墙
                """);
        assertNull(desk.handle(OWNER, LibraryDesk.SKILL, LibraryDesk.RELOAD, new JsonObject()).problem());
        JsonObject target = new JsonObject();
        target.addProperty("id", "masonry");

        assertEquals("unknown operation", desk.handle(OWNER, LibraryDesk.SKILL, LibraryDesk.DISABLE, target).problem(),
                "技能按同伴挂:用不用只看挂没挂在她身上,没有玩家层的开关");
        assertEquals("unknown operation", desk.handle(OWNER, LibraryDesk.SKILL, LibraryDesk.ENABLE, target).problem());
        assertFalse(row(LibraryDesk.SKILL, "masonry").has("enabled"), "行上不带开关");
    }

    @Test
    void markdownIsLiteralThroughScanRenameAndCombinedEdit() throws Exception {
        Path file = dir.resolve("library/persona/小焰.md");
        Files.createDirectories(file.getParent());
        String body = "\uFEFF---\r\nname: 另一个名字\r\nauthor: 原作者\r\n---\r\n\r\n旧正文  \r\n";
        Files.writeString(file, body);
        assertNull(desk.handle(OWNER, LibraryDesk.PERSONA, LibraryDesk.RELOAD, new JsonObject()).problem());
        var personas = new PersonaLibrary(hub.library(PersonaLibrary.KIND));
        assertEquals("小焰", personas.get("小焰").name());
        assertEquals(body, personas.get("小焰").text());
        assertEquals(body, row(LibraryDesk.PERSONA, "小焰").get("text").getAsString());

        var edit = json("{\"id\":\"小焰\",\"name\":\"焰 焰.md\"}");
        edit.addProperty("text", body);
        assertNull(desk.handle(OWNER, LibraryDesk.PERSONA, LibraryDesk.PUT, edit).problem());
        assertFalse(Files.exists(file));
        assertEquals(body, Files.readString(file.resolveSibling("焰 焰.md.md")));
        edit.addProperty("id", "焰 焰.md");
        edit.addProperty("name", "小焰");
        edit.addProperty("text", "  新正文  ");
        assertNull(desk.handle(OWNER, LibraryDesk.PERSONA, LibraryDesk.PUT, edit).problem());
        assertEquals("  新正文  ", Files.readString(file));
        assertEquals("  新正文  ", personas.get("小焰").text());
        edit.addProperty("id", "小焰");
        edit.addProperty("text", "---\nname: 不读\n---\n");
        assertNull(desk.handle(OWNER, LibraryDesk.PERSONA, LibraryDesk.PUT, edit).problem());
        assertEquals("---\nname: 不读\n---\n", personas.get("小焰").text());
    }

    @Test
    void invalidOrOccupiedNamesAndStaleEditsDoNotModifyFilesOrReferences() throws Exception {
        var create = json("{\"name\":\"甲\",\"text\":\"旧\"}");
        create(LibraryDesk.PERSONA, create);
        Path original = dir.resolve("library/persona/甲.md");
        Path other = Files.writeString(original.resolveSibling("乙.md"), "外部");
        Path ref = binding("{\"v\":2,\"persona\":\"甲\"}");
        assertEquals(LibraryDesk.NAME_IN_USE, desk.handle(OWNER, LibraryDesk.PERSONA, LibraryDesk.PUT, create).problem());
        var edit = json("{\"id\":\"甲\",\"name\":\"乙\",\"text\":\"改\"}");
        assertEquals(LibraryDesk.NAME_IN_USE, desk.handle(OWNER, LibraryDesk.PERSONA, LibraryDesk.PUT, edit).problem());
        for (String name : List.of("..", " 乙", "CON.foo", "甲/乙", "X.", "雪".repeat(66))) {
            edit.addProperty("name", name);
            assertNotNull(desk.handle(OWNER, LibraryDesk.PERSONA, LibraryDesk.PUT, edit).problem());
        }
        assertEquals("旧", Files.readString(original));
        Files.writeString(original, "外部编辑");
        edit.addProperty("name", "甲");
        assertNotNull(desk.handle(OWNER, LibraryDesk.PERSONA, LibraryDesk.PUT, edit).problem());
        assertEquals("外部编辑", Files.readString(original));
        assertEquals("外部", Files.readString(other));
        assertEquals("甲", json(Files.readString(ref)).get("persona").getAsString());
        try (var files = Files.list(original.getParent())) {
            assertEquals(2, files.count());
        }
    }

    @Test
    void renamingDoesNotInheritADisabledSwitchFromADeletedFile() {
        create(LibraryDesk.PERSONA, json("{\"name\":\"甲\",\"text\":\"原文\"}"));
        create(LibraryDesk.PERSONA, json("{\"name\":\"乙\",\"text\":\"已删\"}"));
        Library library = hub.library(PersonaLibrary.KIND);
        library.setEnabled(EntryId.own("乙"), false);
        assertNull(library.delete(EntryId.own("乙")));
        var edit = json("{\"id\":\"甲\",\"name\":\"乙\",\"text\":\"原文\"}");
        assertNull(desk.handle(OWNER, LibraryDesk.PERSONA, LibraryDesk.PUT, edit).problem());
        assertTrue(library.enabled(EntryId.own("乙")));
        open();
        assertTrue(hub.library(PersonaLibrary.KIND).enabled(EntryId.own("乙")));
    }

    @Test
    void aConcurrentBindingEditIsNotLostWhenAReferenceUpdateIsRolledBack() throws Exception {
        String before = "{\"v\":2,\"persona\":\"甲\"}";
        Path first = binding(before);
        Path second = binding(before);
        Path changed = first.compareTo(second) < 0 ? second : first;
        var refs = EntryReferences.plan(dir, PersonaLibrary.KIND, "甲", "乙", EntryReferences.Operation.RENAME);
        Files.writeString(changed, "{}");
        assertThrows(java.io.IOException.class, refs::apply);
        refs.rollback();
        assertEquals("{}", Files.readString(changed));
        assertEquals(before, Files.readString(changed.equals(first) ? second : first));
    }

    @Test
    void unreadableReferenceCancelsTheRenameBeforeMovingAnything() throws Exception {
        create(LibraryDesk.PERSONA, json("{\"name\":\"甲\",\"text\":\"旧\"}"));
        Path reference = binding("{\"v\":2,\"persona\":\"甲\"}");
        binding("{");
        var edit = json("{\"id\":\"甲\",\"name\":\"乙\",\"text\":\"新\"}");
        assertNotNull(desk.handle(OWNER, LibraryDesk.PERSONA, LibraryDesk.PUT, edit).problem());
        assertEquals("旧", Files.readString(dir.resolve("library/persona/甲.md")));
        assertFalse(Files.exists(dir.resolve("library/persona/乙.md")));
        assertEquals("甲", json(Files.readString(reference)).get("persona").getAsString());
    }
}
