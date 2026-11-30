package com.dwinovo.numen.api.client.agent;

import com.dwinovo.numen.api.library.EntryId;
import com.dwinovo.numen.api.mind.LibraryDesk;
import com.dwinovo.numen.api.network.payload.LibraryPayload;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
        own.add(skill("my:fishing", "fishing", "我的钓鱼"));
        ClientCompanions.library().onPayload(new LibraryPayload(LibraryDesk.SKILL, own.toString(), ""));

        List<ClientLibraries.Skill> rows = ClientLibraries.skills(List.of(EntryId.mine("fishing"), EntryId.mine("删掉了")));

        assertEquals(List.of("fishing", "my:删掉了"), rows.stream().map(ClientLibraries.Skill::name).toList());
        assertEquals(List.of(false, true), rows.stream().map(ClientLibraries.Skill::missing).toList(),
                "挂着、库里却没有的那一条留在名单上,标缺失");
    }

    private static JsonObject skill(String id, String name, String description) {
        JsonObject o = row(id, "");
        o.addProperty("skill", name);
        o.addProperty("description", description);
        return o;
    }

    @Test
    void whatSheIsBoundToIsTheEntryWithThatId() {
        JsonObject renamed = row("my:小焰", "我的");
        renamed.addProperty("name", "小焰改了名");
        personas(row("numen:冷面", "自带的"), renamed);

        assertEquals("我的", ClientLibraries.persona(EntryId.parse("my:小焰")).text());
        assertEquals("小焰改了名", ClientLibraries.persona(EntryId.parse("my:小焰")).name(), "id 不变,名字是改过的");
        assertEquals("自带的", ClientLibraries.persona(EntryId.parse("numen:冷面")).text());
        assertNull(ClientLibraries.persona(EntryId.parse("my:不存在")), "删掉了");
    }
}
