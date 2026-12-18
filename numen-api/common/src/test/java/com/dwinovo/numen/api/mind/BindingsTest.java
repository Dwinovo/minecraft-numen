package com.dwinovo.numen.api.mind;

import com.dwinovo.numen.api.library.EntryId;
import com.dwinovo.numen.api.store.Io;
import com.dwinovo.numen.api.store.JsonDoc;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 她的绑定文件读回来和写出去的一样,一项只记条目的 id;第 1 版里"谁绑的 + id"的值升到第 2 版时只留 id;多选的一项"没定过"与"定成空的"分得开。
 */
class BindingsTest {

    @TempDir
    Path dir;

    private static JsonObject json(String text) {
        return JsonParser.parseString(text).getAsJsonObject();
    }

    @Test
    void eachItemIsTheIdOfAnEntryAndSurvivesTheFile() {
        Bindings written = Bindings.NONE
                .with(Slot.PROVIDER, EntryId.mine("档案"))
                .with(Slot.PERSONA, new EntryId("numen", "小焰"))
                .wearing("abc-slim");

        JsonObject file = json(written.toJson().toString());

        assertEquals("my:档案", file.get("provider").getAsString());
        assertEquals("numen:小焰", file.get("persona").getAsString());
        assertEquals("abc-slim", file.get("skin").getAsString());
        assertEquals(written, Bindings.read(file));
    }

    @Test
    void aFirstVersionFileKeepsOnlyTheIdsOfWhatWasBound() throws IOException {
        Path file = dir.resolve(Bindings.FILE);
        Files.writeString(file, "{\"provider\":{\"by\":\"" + java.util.UUID.randomUUID() + "\",\"id\":\"my:档案\"},"
                + "\"persona\":\"numen:小焰\",\"voice\":{\"by\":\"谁\"},\"skin\":\"abc-slim\"}");

        Bindings read = Bindings.read(new JsonDoc(file, Bindings.FORMAT, Io.direct(e -> {
            throw e;
        })).read().orElseThrow());

        assertEquals(Map.of(Slot.PROVIDER, EntryId.mine("档案"), Slot.PERSONA, new EntryId("numen", "小焰")), read.slots(),
                "带着绑的人的值只留 id,只有 id 的照旧;没有 id 的那一项指不到东西");
        assertEquals("abc-slim", read.skin());
    }

    @Test
    void notChosenAndChosenEmptyAreTwoThingsAndBothSurviveTheFile() {
        assertNull(Bindings.read(json("{}")).mounted(Mount.SKILLS), "文件里没有这一项:没定过");

        Bindings none = Bindings.NONE.mounting(Mount.SKILLS, java.util.List.of());
        assertEquals(java.util.List.of(), Bindings.read(json(none.toJson().toString())).mounted(Mount.SKILLS), "定成空的");
        assertTrue(!none.isEmpty(), "定成空的也是定过了,要落盘");

        Bindings two = Bindings.NONE.mounting(Mount.SKILLS, java.util.List.of(new EntryId("minecraft", "the-end"),
                EntryId.mine("钓鱼")));
        assertEquals(two, Bindings.read(json(two.toJson().toString())));
    }

    @Test
    void chatNameDefaultsToPersonaAndCompanionSurvivesTheFile() {
        assertEquals(ChatName.PERSONA, Bindings.read(json("{}")).chatName(), "旧文件没有这一项:默认显示人设名");

        Bindings written = Bindings.NONE.withChatName(ChatName.COMPANION);
        JsonObject file = json(written.toJson().toString());
        assertEquals("companion", file.get("chatName").getAsString());
        assertEquals(written, Bindings.read(file));
        assertTrue(!written.isEmpty(), "非默认的显示名偏好要落盘");

        assertTrue(Bindings.read(json("{\"chatName\":\"nonsense\"}")).chatName() == ChatName.PERSONA,
                "认不出来的值回落到默认");
        assertTrue(Bindings.NONE.withChatName(ChatName.COMPANION).withChatName(ChatName.PERSONA).isEmpty(),
                "改回默认后没有要记的东西");
    }

    @Test
    void anUnreadableIdIsNotBound() {
        assertNull(Bindings.read(json("{\"persona\":\"没有命名空间\"}")).bound(Slot.PERSONA));
        assertTrue(Bindings.NONE.with(Slot.PROVIDER, EntryId.mine("档案")).with(Slot.PROVIDER, null).isEmpty(),
                "什么都没绑、没穿皮肤的绑定不留文件");
        assertEquals(java.util.List.of(EntryId.mine("钓鱼")), Bindings.read(json("{\"skills\": [\"坏了\", \"my:钓鱼\"]}"))
                .mounted(Mount.SKILLS), "读不懂的 id 指不到东西,不在名单上");
    }
}
