package com.dwinovo.numen.api.agent.llm;

import com.dwinovo.numen.api.agent.catalog.Catalog;
import com.dwinovo.numen.api.agent.catalog.ModelsDev;
import com.dwinovo.numen.api.agent.catalog.ThinkingLevel;
import com.dwinovo.numen.api.agent.llm.ConvoState.Msg;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AdaptiveThinkingTest {
    private static final Catalog CATALOG = new Catalog(ModelsDev.parse("""
            {"deepseek":{"name":"DeepSeek","npm":"@ai-sdk/openai-compatible","api":"https://api.deepseek.com",
              "models":{
                "deepseek-v4-flash":{"name":"V4 Flash","reasoning":true,"tool_call":true,
                  "reasoning_options":[{"type":"toggle"},{"type":"effort","values":["low","high","max"]}],
                  "limit":{"context":1000000,"output":393216}}}}}
            """));

    private static LlmEndpoint endpoint(ThinkingLevel level) {
        return EndpointResolver.resolve(new ConnectionProfile("deepseek", null, "deepseek-v4-flash", "",
                null, null, level, 100_000, null, 90_000, null, 0, 0, false), CATALOG, "");
    }

    private static JsonObject request(LlmEndpoint endpoint, ThinkingBudget budget, List<Msg> messages) {
        return NumenLlmClient.forEndpoint(endpoint).requestBody(messages, Pictures.NONE, List.of(), "", "test", budget);
    }

    @Test
    void adaptiveIsAProfileChoiceOnlyWhenTheModelHasControllableLevels() {
        for (boolean declared : List.of(false, true)) {
            var profile = new ConnectionProfile(ConnectionProfile.CUSTOM, "chat", "my-model", "",
                    "https://relay.example/v1", null, ThinkingLevel.ADAPTIVE, 0, null, 0, null, 0, 0, declared);
            LlmEndpoint e = EndpointResolver.resolve(profile, CATALOG, "");
            var supported = e.thinkingPlan();
            assertEquals(ThinkingLevel.AUTO, supported.effective(ThinkingLevel.ADAPTIVE));
            assertEquals(declared ? ThinkingLevel.ADAPTIVE : ThinkingLevel.AUTO, e.thinkingStep().level());
            assertEquals(e.thinkingStep(), supported.withAdaptive().stepFor(ThinkingLevel.ADAPTIVE));
            assertEquals(declared ? ThinkingLevel.HIGH : ThinkingLevel.AUTO,
                    e.optionsFor(0, ThinkingBudget.REPLAN).thinking());
            assertEquals(declared ? ThinkingLevel.OFF : ThinkingLevel.AUTO,
                    e.optionsFor(0, ThinkingBudget.CONTINUE).thinking());
        }
    }

    @Test
    void adaptiveDeepSeekUsesPerRequestEffortWithoutOverridingFixedChoicesOrWindow() {
        LlmEndpoint adaptive = endpoint(ThinkingLevel.ADAPTIVE);
        List<Msg> history = List.of(new Msg.User("mine"));
        JsonObject normal = request(adaptive, ThinkingBudget.NORMAL, history);
        assertEquals("enabled", normal.getAsJsonObject("thinking").get("type").getAsString());
        assertEquals("low", normal.get("reasoning_effort").getAsString());
        assertEquals("high", request(adaptive, ThinkingBudget.REPLAN, history).get("reasoning_effort").getAsString());
        JsonObject routine = request(adaptive, ThinkingBudget.CONTINUE, history);
        assertEquals("disabled", routine.getAsJsonObject("thinking").get("type").getAsString());
        assertFalse(routine.has("reasoning_effort"));
        assertEquals(10_904, adaptive.optionsFor(85_000, ThinkingBudget.CONTINUE).maxTokens());
        assertEquals(ThinkingLevel.ADAPTIVE, adaptive.options().thinking());
        assertEquals("high", request(endpoint(ThinkingLevel.HIGH), ThinkingBudget.CONTINUE, history)
                .get("reasoning_effort").getAsString());
        assertFalse(request(endpoint(ThinkingLevel.AUTO), ThinkingBudget.REPLAN, history).has("thinking"));
    }
}
