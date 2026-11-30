package com.dwinovo.numen.api.mind;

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
import com.dwinovo.numen.api.library.Switches;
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

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 库里一条的身份是 id,建出来就不变:改名只写名字那一项。按 id 记着的东西(她的绑定、偏好里的开关)改名之后都还指着它。
 */
class LibraryDeskRenameTest {

    private static final UUID OWNER = UUID.randomUUID();

    @TempDir
    Path dir;

    private LibraryHub hub;
    private LibraryDesk desk;

    @BeforeEach
    void open() {
        Io io = Io.direct(e -> {
            throw e;
        });
        hub = LibraryHub.local(new Home(dir.resolve("library"), io), Switches.inMemory(), List.of(), java.util.Set.of());
        ProviderLibrary providers = new ProviderLibrary(hub.library(ProviderLibrary.KIND),
                new Keys(new Keychain(new Home(dir.resolve("keys"), io))),
                new ModelCatalog(dir.resolve("cache").resolve("models-dev.json"), () -> ""));
        desk = new LibraryDesk(new LibraryDesk.Sources() {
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
                return null;
            }

            @Override
            public List<LoopHost> brains() {
                return List.of();
            }

            @Override
            public Shipped.Manifest manifest() {
                return hub.manifest();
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

    /** 每种库各走一遍:建、关掉、改名;id 不变,名字换了,开关还关着,绑定还解析得到。 */
    private void renameKeepsTheId(String kind, LibraryKind library, JsonObject draft) {
        draft.addProperty("name", "旧名字");
        String id = create(kind, draft);
        assertEquals("my:旧名字", id);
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
    void renamingAPersonaKeepsItsIdAndOnlyTheBodyGoesIntoThePersona() {
        renameKeepsTheId(LibraryDesk.PERSONA, PersonaLibrary.KIND, json("{\"text\":\"## 身份\\n傲娇\"}"));

        assertEquals("## 身份\n傲娇", row(LibraryDesk.PERSONA, "my:旧名字").get("text").getAsString(), "界面拿到的是正文");
        hub.library(PersonaLibrary.KIND).setEnabled(EntryId.mine("旧名字"), true);
        assertEquals("## 身份\n傲娇", new PersonaLibrary(hub.library(PersonaLibrary.KIND)).get("my:旧名字").text(),
                "进 <persona> 的只有正文,不带元信息");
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
        off.addProperty("id", "my:旧名字");
        assertNull(desk.handle(OWNER, LibraryDesk.MCP_CLIENT, LibraryDesk.DISCONNECT, off).problem());
        assertEquals("新名字", row(LibraryDesk.MCP_CLIENT, "my:旧名字").get("name").getAsString(), "连不连写回条目时名字留着");
    }

    @Test
    void anEntryWithoutANameOfItsOwnIsCalledByItsFileName() {
        String id = create(LibraryDesk.PERSONA, json("{\"name\":\"小焰\",\"text\":\"傲娇\"}"));

        assertEquals("傲娇\n", hub.library(PersonaLibrary.KIND).findAny(EntryId.parse(id)).text(),
                "名字和文件名一样就不写进文件");
        assertEquals("小焰", row(LibraryDesk.PERSONA, id).get("name").getAsString());
    }

    @Test
    void aLibraryChosenPerCompanionHasNoPlayerSwitch() throws java.io.IOException {
        Path skill = java.nio.file.Files.createDirectories(dir.resolve("library/skills/gt/masonry"));
        java.nio.file.Files.writeString(skill.resolve("SKILL.md"), """
                ---
                name: masonry
                description: 砌墙
                ---

                # 砌墙
                """);
        assertNull(desk.handle(OWNER, LibraryDesk.SKILL, LibraryDesk.RELOAD, new JsonObject()).problem());
        JsonObject target = new JsonObject();
        target.addProperty("id", "gt:masonry");

        assertEquals("unknown operation", desk.handle(OWNER, LibraryDesk.SKILL, LibraryDesk.DISABLE, target).problem(),
                "技能按同伴挂:用不用只看挂没挂在她身上,没有玩家层的开关");
        assertEquals("unknown operation", desk.handle(OWNER, LibraryDesk.SKILL, LibraryDesk.ENABLE, target).problem());
        assertFalse(row(LibraryDesk.SKILL, "gt:masonry").has("enabled"), "行上不带开关");
    }

    @Test
    void aMarkdownEntryKeepsTheFrontMatterItDidNotSetAcrossARenameAndABodyEdit() throws java.io.IOException {
        Path file = dir.resolve("library/persona/my/小焰.md");
        java.nio.file.Files.createDirectories(file.getParent());
        java.nio.file.Files.writeString(file, """
                ---
                description: 傲娇的小恶魔
                name: 小焰
                author: 某位玩家
                ---

                旧正文
                """);
        assertNull(desk.handle(OWNER, LibraryDesk.PERSONA, LibraryDesk.RELOAD, new JsonObject()).problem());

        JsonObject renamed = json("{\"id\":\"my:小焰\",\"name\":\"焰焰\",\"text\":\"新正文\"}");
        assertNull(desk.handle(OWNER, LibraryDesk.PERSONA, LibraryDesk.PUT, renamed).problem());
        assertEquals("""
                ---
                description: 傲娇的小恶魔
                name: 焰焰
                author: 某位玩家
                ---

                新正文
                """,
                hub.library(PersonaLibrary.KIND).findAny(EntryId.mine("小焰")).text(),
                "只换名字那一项,在原处;别的键原样、次序不变");

        JsonObject back = json("{\"id\":\"my:小焰\",\"name\":\"小焰\",\"text\":\"新正文\"}");
        assertNull(desk.handle(OWNER, LibraryDesk.PERSONA, LibraryDesk.PUT, back).problem());
        assertEquals("""
                ---
                description: 傲娇的小恶魔
                author: 某位玩家
                ---

                新正文
                """,
                hub.library(PersonaLibrary.KIND).findAny(EntryId.mine("小焰")).text(),
                "名字改回文件名:名字那一项拿掉,别的留着");
    }
}
