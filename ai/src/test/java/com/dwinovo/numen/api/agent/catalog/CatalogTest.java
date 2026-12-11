package com.dwinovo.numen.api.agent.catalog;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 目录:按厂家与型号查、常用厂家、随包快照本身。 */
class CatalogTest {

    private static final Catalog CATALOG = new Catalog(ModelsDev.parse("""
            {"deepseek":{"name":"DeepSeek","npm":"@ai-sdk/openai-compatible","api":"https://new.example/v1",
              "models":{"m1":{"name":"M1","limit":{"context":2000}},"m2":{"name":"M2"}}},
             "kimi":{"name":"Kimi","npm":"@ai-sdk/openai-compatible","models":{}}}
            """));

    @Test
    void aProviderAndItsModelsAreFoundById() {
        assertEquals("DeepSeek", CATALOG.provider("deepseek").name());
        assertEquals("M1", CATALOG.model("deepseek", "m1").name());
        assertEquals(2000, CATALOG.model("deepseek", "m1").contextWindow());
        assertEquals("M2", CATALOG.model("deepseek", "m2").name());
        assertNotNull(CATALOG.provider("kimi"));
    }

    @Test
    void unknownThingsAreNull() {
        assertNull(CATALOG.provider("nope"));
        assertNull(CATALOG.model("deepseek", "nope"));
        assertNull(CATALOG.model("nope", "m1"));
        assertNull(CATALOG.model("deepseek", null));
    }

    @Test
    void providersListsEveryOneInTheOrderOfTheText() {
        assertEquals(List.of("deepseek", "kimi"), CATALOG.providers().stream().map(ProviderInfo::id).toList());
    }

    @Test
    void popularFollowsTheFixedOrderAndSkipsMissing() {
        Catalog c = new Catalog(ModelsDev.parse("""
                {"xai":{"npm":"@ai-sdk/xai","models":{}},"deepseek":{"npm":"x","models":{}},
                 "obscure":{"npm":"x","models":{}}}
                """));
        assertEquals(List.of("deepseek", "xai"), c.popular().stream().map(ProviderInfo::id).toList());
    }

    @Test
    void theBundledSnapshotCoversTheVendorsWeShip() {
        Catalog c = Catalog.bundled();
        for (String id : VendorDefaults.POPULAR) {
            assertNotNull(c.provider(id), id);
            assertTrue(!c.provider(id).models().isEmpty(), id);
            assertTrue(!c.provider(id).baseUrl().isEmpty(), id + " 要有可用的缺省地址");
        }
        assertEquals(VendorDefaults.POPULAR.size(), c.popular().size());
        assertEquals(Api.RESPONSES, c.provider("openai").api(), "OpenAI 官方的 npm 是 @ai-sdk/openai,走 Responses");
        assertEquals(Api.ANTHROPIC, c.provider("anthropic").api());
    }
}
