package com.dwinovo.numen.api.agent.balance;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BalanceSpecTest {

    @Test
    void theWholeSpecSurvivesJson() {
        BalanceSpec spec = BalancePresets.byId("deepseek").spec();
        BalanceSpec back = BalanceSpec.fromJson(spec.toJson(), null);
        assertEquals(spec, back);
    }

    @Test
    void missingFieldsComeFromThePreset() {
        BalanceSpec base = BalancePresets.byId("deepseek").spec();
        JsonObject override = JsonParser.parseString("{\"enabled\":true,\"remaining\":\"data.amount\"}")
                .getAsJsonObject();
        BalanceSpec merged = BalanceSpec.fromJson(override, base);
        assertTrue(merged.enabled());
        assertEquals("{{origin}}/user/balance", merged.url(), "没写的地址沿用预设");
        assertEquals("data.amount", merged.remaining(), "写了的字段盖掉预设");
        assertEquals("balance_infos", merged.rows());
    }

    @Test
    void aBlankScaleFallsBackToOne() {
        BalanceSpec spec = BalanceSpec.fromJson(JsonParser.parseString("{\"scale\":0}").getAsJsonObject(), null);
        assertEquals(1, spec.scale());
    }
}
