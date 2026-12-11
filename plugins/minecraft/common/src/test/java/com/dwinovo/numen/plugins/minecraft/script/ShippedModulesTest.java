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
                "minecraft.inv.smelt(\"minecraft:raw_iron\", {fuel = \"minecraft:coal\"})",
                ApiRegistry.catalog(Modules.factory()), new ArrayList<String>()::add).start());
        assertFalse(done.ok());
        assertEquals("bad_argument", done.failure().get("kind"));
        assertEquals("bad argument #1 'furnace' (Pos|Block expected, got string)\n"
                + "usage: minecraft.inv.smelt(furnace, item, count, opts)", done.failure().get("message"));
    }
}
