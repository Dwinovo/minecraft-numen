package com.dwinovo.numen.api.client.agent;

import com.dwinovo.numen.api.library.EntryId;
import com.dwinovo.numen.api.library.NotLoaded;
import com.dwinovo.numen.api.mind.LibraryDesk;
import com.dwinovo.numen.api.network.payload.LibraryPayload;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 她绑的条目按 id 在这台电脑的库里认,给人看的是库里那一条的名字;技能面板列库里的全部,她挂着、库里却没有的标缺失。
 */
@Tag("mc")
class ClientLibrariesBoundTest {

    @AfterEach
    void forget() {
        ClientCompanions.library().clear();
    }

    private static JsonObject row(String id, String text) {
        JsonObject o = new JsonObject();
        o.addProperty("id", id);
        o.addProperty("name", EntryId.parse(id).name());
        o.addProperty("enabled", true);
        o.addProperty("text", text);
        return o;
    }

    private static void personas(JsonObject... rows) {
        JsonArray table = new JsonArray();
        for (JsonObject row : rows) {
            table.add(row);
        }
        ClientCompanions.library().onPayload(new LibraryPayload(LibraryDesk.PERSONA, table.toString(), ""));
    }

    @Test
    void theSkillsPanelListsTheLibraryAndMarksWhatSheMountsThatTheLibraryLacks() {
        JsonArray own = new JsonArray();
        own.add(skill("fishing", "fishing", "我的钓鱼"));
        JsonObject shipped = skill("tlm:fishing", "tlm:fishing", "插件的钓鱼");
        shipped.addProperty("source", "tlm");
        own.add(shipped);
        ClientCompanions.library().onPayload(new LibraryPayload(LibraryDesk.SKILL, own.toString(), ""));

        List<ClientLibraries.Skill> rows = ClientLibraries.skills(List.of(EntryId.own("fishing"), EntryId.parse("tlm:卸了")));

        assertEquals(List.of("fishing", "tlm:fishing", "tlm:卸了"), rows.stream().map(ClientLibraries.Skill::skill).toList());
        assertEquals(List.of(false, false, true), rows.stream().map(ClientLibraries.Skill::missing).toList(),
                "挂着、库里却没有的那一条留在名单上,标缺失");
    }

    @Test
    void aSkillThatWasNotLoadedIsNotOneOfTheSkills() {
        JsonArray table = new JsonArray();
        table.add(skill("fishing", "fishing", "钓鱼"));
        JsonObject missed = new JsonObject();
        missed.addProperty("id", "tlm/angling");
        missed.addProperty("name", "angling");
        missed.addProperty("source", "tlm");
        missed.addProperty("notLoaded", NotLoaded.Reason.DUPLICATE.name());
        missed.addProperty("winner", "tlm:fishing");
        missed.addProperty("path", "/numen/skills/angling");
        table.add(missed);
        ClientCompanions.library().onPayload(new LibraryPayload(LibraryDesk.SKILL, table.toString(), ""));

        assertEquals(List.of("fishing"), ClientLibraries.skills().stream().map(ClientLibraries.Skill::skill).toList());
        assertEquals(List.of(new NotLoaded("angling", "tlm", NotLoaded.Reason.DUPLICATE, "tlm:fishing", "/numen/skills/angling")),
                ClientLibraries.notLoadedSkills().stream().map(ClientLibraries.Skill::problem).toList());
    }

    @Test
    void aShippedEntryIsAlreadyCopiedOnceTheOwnerHasOneWithItsFileName() {
        JsonObject shipped = row("numen:小焰", "自带的");
        shipped.addProperty("name", "小焰");
        shipped.addProperty("source", "numen");
        personas(shipped);
        ClientLibraries.Base bundled = ClientLibraries.persona(EntryId.parse("numen:小焰")).base();

        assertFalse(bundled.own());
        assertFalse(ClientLibraries.copied(LibraryDesk.PERSONA, bundled));
        personas(row("小焰", "我的"), shipped);
        assertTrue(ClientLibraries.copied(LibraryDesk.PERSONA, bundled));
    }

    private static JsonObject skill(String id, String name, String description) {
        JsonObject o = row(id, "");
        o.addProperty("skill", name);
        o.addProperty("description", description);
        return o;
    }

    @Test
    void whatSheIsBoundToIsTheEntryWithThatId() {
        JsonObject renamed = row("小焰改了名", "我的");
        personas(row("冷面", "自带的"), renamed);

        assertNull(ClientLibraries.persona(EntryId.parse("小焰")));
        assertEquals("我的", ClientLibraries.persona(EntryId.parse("小焰改了名")).text());
        assertEquals("小焰改了名", ClientLibraries.persona(EntryId.parse("小焰改了名")).name());
        assertEquals("自带的", ClientLibraries.persona(EntryId.parse("冷面")).text());
        assertNull(ClientLibraries.persona(EntryId.parse("不存在")), "删掉了");
    }
}
