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
 * 她的绑定文件读回来和写出去的一样,一项只记条目的 id;旧版文件里的值一步步升上来(第 1 版"谁绑的 + id"只留 id,第 2 版的 id 去掉命名空间);多选的一项"没定过"与"定成空的"分得开。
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
                .with(Slot.PROVIDER, EntryId.own("档案"))
                .with(Slot.PERSONA, EntryId.parse("numen:小焰"))
                .wearing("abc-slim");

        JsonObject file = json(written.toJson().toString());

        assertEquals("档案", file.get("provider").getAsString());
        assertEquals("numen:小焰", file.get("persona").getAsString());
        assertEquals("abc-slim", file.get("skin").getAsString());
        assertEquals(written, Bindings.read(file));
    }

    @Test
    void aFirstVersionFileKeepsOnlyTheIdsOfWhatWasBound() throws IOException {
        Path file = dir.resolve(Bindings.FILE);
        Files.writeString(file, "{\"provider\":{\"by\":\"" + java.util.UUID.randomUUID() + "\",\"id\":\"档案\"},"
                + "\"persona\":\"numen:小焰\",\"voice\":{\"by\":\"谁\"},\"skin\":\"abc-slim\"}");

        Bindings read = Bindings.read(new JsonDoc(file, Bindings.FORMAT, Io.direct(e -> {
            throw e;
        })).read().orElseThrow());

        assertEquals(Map.of(Slot.PROVIDER, EntryId.own("档案"), Slot.PERSONA, EntryId.parse("numen:小焰")), read.slots(),
                "带着绑的人的值只留 id,只有 id 的照旧;没有 id 的那一项指不到东西");
        assertEquals("abc-slim", read.skin());
    }

    @Test
    void notChosenAndChosenEmptyAreTwoThingsAndBothSurviveTheFile() {
        assertNull(Bindings.read(json("{}")).mounted(Mount.SKILLS), "文件里没有这一项:没定过");

        Bindings none = Bindings.NONE.mounting(Mount.SKILLS, java.util.List.of());
        assertEquals(java.util.List.of(), Bindings.read(json(none.toJson().toString())).mounted(Mount.SKILLS), "定成空的");
        assertTrue(!none.isEmpty(), "定成空的也是定过了,要落盘");

        Bindings two = Bindings.NONE.mounting(Mount.SKILLS, java.util.List.of(EntryId.parse("minecraft:the-end"),
                EntryId.own("钓鱼")));
        assertEquals(two, Bindings.read(json(two.toJson().toString())));
    }

    @Test
    void anUnreadableIdIsNotBound() {
        assertNull(Bindings.read(json("{\"persona\":\"a/b\"}")).bound(Slot.PERSONA));
        assertTrue(Bindings.NONE.with(Slot.PROVIDER, EntryId.own("档案")).with(Slot.PROVIDER, null).isEmpty(),
                "什么都没绑、没穿皮肤的绑定不留文件");
        assertEquals(java.util.List.of(EntryId.own("钓鱼")), Bindings.read(json("{\"skills\": [\"a/b\", \"钓鱼\"]}"))
                .mounted(Mount.SKILLS), "读不懂的 id 指不到东西,不在名单上");
    }
}
