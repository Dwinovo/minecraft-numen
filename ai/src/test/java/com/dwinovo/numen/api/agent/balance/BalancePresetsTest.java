package com.dwinovo.numen.api.agent.balance;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BalancePresetsTest {

    @Test
    void detectsByHostLabelBoundary() {
        assertEquals("deepseek", BalancePresets.detectId("https://api.deepseek.com/v1"));
        assertNull(BalancePresets.detectId("https://api.deepseek.com.evil/v1"));
        assertEquals("siliconflow-cn", BalancePresets.detectId("https://api.siliconflow.cn/v1"));
        assertEquals("siliconflow", BalancePresets.detectId("https://api.siliconflow.com/v1"));
        assertEquals("openrouter", BalancePresets.detectId("https://openrouter.ai/api/v1"));
        assertEquals("novita", BalancePresets.detectId("https://api.novita.ai/openai"));
        assertEquals("xiaomi", BalancePresets.detectId("https://api.xiaomimimo.com/v1"));
        assertEquals("zhipuai", BalancePresets.detectId("https://open.bigmodel.cn/api/paas/v4"));
        assertEquals("zai", BalancePresets.detectId("https://api.z.ai/api/paas/v4"));
        assertNull(BalancePresets.detectId("https://example.com"));
    }

    @Test
    void hostOfStripsSchemePathPortAndUserInfo() {
        assertEquals("api.deepseek.com", BalancePresets.hostOf("https://api.deepseek.com/v1"));
        assertEquals("api.deepseek.com", BalancePresets.hostOf("api.deepseek.com:443/v1"));
        assertEquals("api.deepseek.com", BalancePresets.hostOf("https://user:pw@api.deepseek.com/v1"));
    }

    @Test
    void effectiveUsesDetectedPresetAndLetsTheProfileOverrideIt() {
        BalanceSpec auto = BalanceSpec.effective("api.deepseek.com", "https://api.deepseek.com", null);
        assertNotNull(auto);
        assertEquals("{{origin}}/user/balance", auto.url());
        assertFalse(auto.enabled(), "默认关闭，要玩家在档案里打开");

        BalanceSpec on = BalanceSpec.effective("api.deepseek.com", "https://api.deepseek.com",
                JsonParser.parseString("{\"enabled\":true}").getAsJsonObject());
        assertNotNull(on);
        assertTrue(on.enabled());
        assertEquals("balance_infos", on.rows());

        BalanceSpec custom = BalanceSpec.effective("example.com", "https://example.com",
                JsonParser.parseString("{\"enabled\":true,\"url\":\"{{baseUrl}}/balance\",\"remaining\":\"data.amount\"}")
                        .getAsJsonObject());
        assertNotNull(custom);
        assertEquals("{{baseUrl}}/balance", custom.url());
        assertEquals("data.amount", custom.remaining());
        assertNull(BalanceSpec.effective("example.com", "https://example.com", null));
    }

    @Test
    void zhipuAndZaiSendTheKeyWithoutBearerAndKeepCurrencyApart() {
        BalancePresets.Preset zhipu = BalancePresets.byId("zhipuai");
        assertEquals("{{apiKey}}", zhipu.spec().headers().get("Authorization").getAsString());
        assertEquals("CNY", zhipu.spec().unit());
        BalancePresets.Preset zai = BalancePresets.byId("zai");
        assertEquals("{{apiKey}}", zai.spec().headers().get("Authorization").getAsString());
        assertEquals("USD", zai.spec().unit());
    }

    @Test
    void generalTemplateExistsButIsNotAutoDetected() {
        assertNotNull(BalancePresets.byId("general"));
        assertTrue(BalancePresets.byId("general").hosts().isEmpty());
        assertFalse(BalancePresets.hostTable().containsKey("general"));
    }
}
