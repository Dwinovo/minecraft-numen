package com.dwinovo.numen.api.mind;

import com.dwinovo.numen.api.agent.llm.ConnectionProfile;
import com.dwinovo.numen.api.agent.llm.ModelCatalog;
import com.dwinovo.numen.api.agent.llm.ProviderLibrary;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** 配置表单问的那份草稿:列出来的思考档位就是请求发得出去的那些。 */
class ProviderFormTest {

    private static final ModelCatalog CATALOG = new ModelCatalog(() -> "");

    private static JsonObject preview(String provider, String model, String baseUrl, boolean reasoning) {
        ConnectionProfile draft = new ConnectionProfile(provider, "chat", model, "", baseUrl, null, null, 0, null, 0,
                null, 0, 0, reasoning);
        JsonObject body = new JsonObject();
        body.add("draft", ProviderLibrary.profileToJson(draft));
        return ProviderForm.answer(CATALOG, body).getAsJsonObject("preview");
    }

    private static List<String> levels(JsonObject preview) {
        List<String> out = new ArrayList<>();
        for (JsonElement step : preview.getAsJsonArray("steps")) {
            out.add(step.getAsJsonObject().get("level").getAsString());
        }
        return out;
    }

    @Test
    void theLevelsOfADeclaredModelFollowTheAddressTyped() {
        JsonObject relay = preview(ConnectionProfile.CUSTOM, "my-model", "https://relay.example/v1", true);
        assertFalse(relay.get("inCatalog").getAsBoolean());
        assertEquals(List.of("auto", "off", "low", "medium", "high"), levels(relay));

        assertEquals(List.of("auto", "off", "medium"), levels(preview(ConnectionProfile.CUSTOM, "my-model",
                "https://open.bigmodel.cn/api/paas/v4", true)), "这家只有开关,不列发不出去的档");
        assertEquals(List.of("auto"), levels(preview(ConnectionProfile.CUSTOM, "my-model",
                "https://relay.example/v1", false)));
    }

    @Test
    void theDefaultAddressIsTheCatalogsAndNotTheOverride() {
        JsonObject own = preview("deepseek", "deepseek-chat", "https://relay.example/v1", false);
        assertEquals("https://api.deepseek.com", own.get("baseUrl").getAsString());
    }
}
