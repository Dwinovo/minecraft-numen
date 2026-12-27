package com.dwinovo.numen.plugins.minecraft.script;

import com.dwinovo.numen.api.script.Modules;
import com.dwinovo.numen.api.sdk.ApiRegistry;
import com.dwinovo.numen.plugins.minecraft.NumenApiFixture;
import com.dwinovo.numen.script.ScriptRun;
import com.dwinovo.numen.script.lua.LuaEngine;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

/** 随模组发布的模块函数也按注解核对实参:错在调用的那一行,说是哪个形参(#176)。 */
class ShippedModulesTest {

    @BeforeAll
    static void install() {
        NumenApiFixture.install();
    }

    @Test
    void smeltWithItsArgumentsInTheWrongPlacesSaysWhichParameter() {
        ScriptRun.Done done = assertInstanceOf(ScriptRun.Done.class, new LuaEngine().start("t",
                "minecraft.smelt(\"minecraft:raw_iron\", {fuel = \"minecraft:coal\"})",
                ApiRegistry.catalog(Modules.factory()), new ArrayList<String>()::add).start());
        assertFalse(done.ok());
        assertEquals("bad_argument", done.failure().get("kind"));
        assertEquals("bad argument #1 'furnace' (Pos|Block expected, got string)\n"
                + "usage: minecraft.smelt(furnace, item, count, opts)", done.failure().get("message"));
    }

    private static ScriptRun.Done run(String expression, Object... replies) {
        ScriptRun run = new LuaEngine().start("t", expression, ApiRegistry.catalog(Modules.factory()), s -> {});
        try {
            ScriptRun.Step step = run.start();
            for (int i = 0; i < replies.length; i += 2) {
                var call = assertInstanceOf(ScriptRun.Call.class, step);
                assertEquals(replies[i], call.function());
                step = run.resume(ScriptRun.Result.ok(replies[i+1]));
            }
            return assertInstanceOf(ScriptRun.Done.class, step);
        } finally {
            run.close();
        }
    }

    @Test void orderStopsAtChangedOrDoneAndChecksAgainBeforeDelivery() {
        String code = "return minecraft.run_order('gate', 8).action";
        var done = Map.of("action","done");
        for (var end : List.of("done","changed","need")) {
            assertEquals(end, run(code, "minecraft.order_step", Map.of("action",end)).value());
        }
        var pos = Map.of("x",4,"y",2,"z",3);
        var deposit = Map.of("action","deposit","at",pos,"amount",8,"item","minecraft:iron_ingot");
        var nearby = Map.of("pos",pos);
        assertEquals("done", run(code, "minecraft.order_step", deposit, "minecraft.entities", List.of(),
                "minecraft.self",nearby, "minecraft.order_step", deposit, "minecraft.order_station",8,
                "minecraft.order_step",done).value());
        assertEquals("changed", run(code,"minecraft.order_step",deposit,"minecraft.entities",List.of(),
                "minecraft.self",nearby,"minecraft.order_step",Map.of("action","changed")).value());
        assertFalse(run(code, "minecraft.order_step",deposit,"minecraft.entities",List.of("skeleton")).ok());
        assertFalse(run("minecraft.run_order('gate',129)").ok());
    }
}
