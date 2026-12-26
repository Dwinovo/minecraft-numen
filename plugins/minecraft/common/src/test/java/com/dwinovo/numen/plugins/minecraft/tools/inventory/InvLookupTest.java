package com.dwinovo.numen.plugins.minecraft.tools.inventory;

import com.dwinovo.numen.plugins.minecraft.NumenApiFixture;
import com.dwinovo.numen.api.program.ClientTransport;
import com.dwinovo.numen.api.script.Modules;
import com.dwinovo.numen.api.sdk.ApiTester;
import com.dwinovo.numen.api.sdk.Dispatcher;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * 三个查询函数 {@code minecraft.recipes|uses|info} 只答游戏自己知道的:{@code info} 交回物品事实、没有说明文字;物品写错是参数错误。
 * 从她的入口跑;这里没有身体,配方要她的背包,所以只钉不要身体的那几条。
 */
@Tag("mc")
class InvLookupTest {

    private static boolean booted;

    @BeforeAll
    static void install() {
        try {
            net.minecraft.SharedConstants.tryDetectVersion();
            net.minecraft.server.Bootstrap.bootStrap();
            booted = true;
        } catch (Throwable t) {
            booted = false;
        }
        if (booted) {
            NumenApiFixture.install();
        }
    }

    @Test
    void infoGivesTheGamesFactsAndNoNotes() {
        assumeTrue(booted, "Minecraft 引导不可用,跳过查询函数钉桩");
        ApiTester.Run run = ApiTester.run(null, UUID.randomUUID(), "return minecraft.item_info(\"minecraft:iron_pickaxe\")");
        assertTrue(run.ok(), run.message());
        JsonObject result = run.returned().getAsJsonObject();
        assertEquals("minecraft:iron_pickaxe", result.getAsJsonObject("facts").get("item").getAsString());
        assertEquals(0, result.getAsJsonArray("notes").size(), result.toString());
    }

    @Test
    void searchesThroughTheClientApiWithNamespaceAndLimit() {
        assumeTrue(booted, "Minecraft 引导不可用,跳过查询函数钉桩");
        UUID her = UUID.randomUUID();
        ApiTester.Run run = ApiTester.run(null, her, """
                local groups = minecraft.search_items({"iron-ingot", "rail"}, {namespace = "minecraft", limit = 1})
                return {first = groups[1].resolved, second = groups[2].items[1].item, more = groups[2].omitted}
                """, Modules.of(her), new ClientTransport() {
                    @Override
                    public void request(Request request, java.util.function.Consumer<String> done) {
                        Dispatcher.client(request.function(), request.arguments(), request.companion(), null, done);
                    }

                    @Override
                    public void cancel(String callId) { }
                });
        assertTrue(run.ok(), run.message());
        JsonObject result = run.returned().getAsJsonObject();
        assertEquals("minecraft:iron_ingot", result.get("first").getAsString());
        assertEquals("minecraft:rail", result.get("second").getAsString());
        assertTrue(result.get("more").getAsInt() > 0);
    }

    @Test
    void aWrongItemIsAnArgumentError() {
        assumeTrue(booted, "Minecraft 引导不可用,跳过查询函数钉桩");
        ApiTester.Run run = ApiTester.run(null, UUID.randomUUID(), "return minecraft.recipes(\"minecraft:no_such_item\")");

        assertFalse(run.ok());
        assertTrue(run.message().contains("bad_argument") && run.message().contains("there is no item minecraft:no_such_item"),
                run.message());
    }
}
