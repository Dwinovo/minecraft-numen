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
    void blankFieldsStillComeFromThePreset() {
        BalanceSpec base = BalancePresets.byId("deepseek").spec();
        JsonObject override = JsonParser.parseString(
                "{\"enabled\":true,\"url\":\"  \",\"rows\":\"\",\"headers\":{}}").getAsJsonObject();
        BalanceSpec merged = BalanceSpec.fromJson(override, base);
        assertTrue(merged.enabled());
        assertEquals(base.url(), merged.url(), "清空的地址沿用预设");
        assertEquals(base.rows(), merged.rows(), "清空的路径沿用预设");
        assertEquals(base.headers(), merged.headers(), "清空的请求头沿用预设");
    }

    @Test
    void aBlankScaleFallsBackToOne() {
        BalanceSpec spec = BalanceSpec.fromJson(JsonParser.parseString("{\"scale\":0}").getAsJsonObject(), null);
        assertEquals(1, spec.scale());
    }
}
