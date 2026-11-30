package com.dwinovo.numen.api.client.agent;

import com.dwinovo.numen.api.entity.Attendance;
import com.dwinovo.numen.api.entity.Keeper;
import com.dwinovo.numen.api.library.EntryId;
import com.dwinovo.numen.api.mind.LibraryDesk;
import com.dwinovo.numen.api.network.payload.LibraryPayload;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 她绑的条目按 id 在这台电脑的库里认,给人看的是库里那一条的名字。她用得了的技能在创建者的电脑上:分享来的这里看不到。
 */
@Tag("mc")
class ClientLibrariesBoundTest {

    private static final UUID ME = UUID.randomUUID();
    private static final UUID FRIEND = UUID.randomUUID();

    @AfterEach
    void forget() {
        ClientCompanions.library().clear();
        NumenRoster.instance().clear();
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
    void aSharedCompanionsSkillsAreNotMineEither() {
        UUID mine = UUID.randomUUID();
        UUID shared = UUID.randomUUID();
        NumenRoster.instance().replaceAll("w1", List.of(
                new NumenRoster.Entry(mine, "小焰", false, Attendance.Outside.NONE, List.of(new Keeper(ME, "我"))),
                new NumenRoster.Entry(shared, "阿岩", false, Attendance.Outside.NONE,
                        List.of(new Keeper(FRIEND, "小柚"), new Keeper(ME, "我")))));
        JsonArray own = new JsonArray();
        own.add(skill("my:fishing", "fishing", "我的钓鱼", true));
        own.add(skill("my:mining", "mining", "我关掉的", false));
        ClientCompanions.library().onPayload(new LibraryPayload(LibraryDesk.SKILL, own.toString(), ""));
        assertEquals(List.of(new ClientLibraries.HerSkill("fishing", "我的钓鱼")), ClientLibraries.skillsOf(mine, ME),
                "我创建的:我技能库里开着的");
        assertEquals(List.of(), ClientLibraries.skillsOf(shared, ME),
                "分享来的:技能在她创建者的电脑上,这里看不到,我自己的技能库管不着她");
        assertEquals(List.of(new ClientLibraries.HerSkill("fishing", "我的钓鱼")), ClientLibraries.skillsOf(null, ME),
                "没指明哪一只:我自己的");
    }

    private static JsonObject skill(String id, String name, String description, boolean enabled) {
        JsonObject o = row(id, "");
        o.addProperty("skill", name);
        o.addProperty("description", description);
        o.addProperty("enabled", enabled);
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
