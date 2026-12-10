package com.dwinovo.numen.api.agent.llm;

import com.dwinovo.numen.api.agent.catalog.Api;
import com.dwinovo.numen.api.agent.catalog.ThinkingTable;
import com.dwinovo.numen.api.agent.provider.AssistantTurn;
import com.dwinovo.numen.api.agent.provider.Compats;
import com.dwinovo.numen.api.agent.provider.LlmProvider;
import com.dwinovo.numen.api.agent.provider.LlmToolCall;
import com.dwinovo.numen.api.agent.provider.ModelSpec;
import com.dwinovo.numen.api.agent.provider.Picture;
import com.dwinovo.numen.api.agent.provider.RequestOptions;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 工具结果交给模型的是什么——文字加按引用取来的图,只在 {@link WireHistory} 算:三种协议、型号收不收图、字节在不在手边、
 * 同一份历史每次算出同样的字节。
 */
class WireHistoryTest {

    private static final Picture PNG = new Picture("image/png", new byte[] {1, 2, 3});
    private static final Pictures HAVE_P1 = id -> id.equals("p1") ? PNG : null;

    private static LlmEndpoint endpoint(Api api, boolean images) {
        return new LlmEndpoint("p", "https://example.test", Map.of(), "k", "",
                new ModelSpec("m", ThinkingTable.AUTO_ONLY, true, images), 64_000,
                Compats.resolve(api, "p", "m", "https://example.test", ThinkingTable.AUTO_ONLY, null),
                RequestOptions.NONE, 16_384, 20_000);
    }

    private static ConvoState.Msg calls(String... ids) {
        return new ConvoState.Msg.Assistant(new AssistantTurn("", java.util.Arrays.stream(ids)
                .map(id -> new LlmToolCall(id, "t", "{}")).toList(), null));
    }

    private static ConvoState.Msg withPicture(String id, String text) {
        return new ConvoState.Msg.Tool(id, ToolOutcome.success(text, List.of(new KeptPicture(new PictureRef("p1", "image/png"), ""))));
    }

    private static ConvoState.Msg ownerWithPicture(String text) {
        return new ConvoState.Msg.User(text, false, "player@ab12cd", List.of(new PictureRef("p1", "image/png")));
    }

    private static List<JsonObject> wire(Api api, boolean images, Pictures pictures, ConvoState.Msg... history) {
        LlmEndpoint endpoint = endpoint(api, images);
        return WireHistory.of(ProtocolView.forWire(List.of(history)), LlmProvider.of(endpoint.compat()), endpoint,
                pictures);
    }

    @Test
    void anthropicCarriesThePictureInsideTheResultAndTwoResultsShareOneUserMessage() {
        List<JsonObject> out = wire(Api.ANTHROPIC, true, HAVE_P1, new ConvoState.Msg.User("go"), calls("a", "b"),
                new ConvoState.Msg.Tool("a", ToolOutcome.success("plain")), withPicture("b", "saw"));

        assertEquals(3, out.size());
        JsonArray blocks = out.get(2).getAsJsonArray("content");
        assertEquals(2, blocks.size());
        assertEquals("plain", blocks.get(0).getAsJsonObject().get("content").getAsString());
        JsonArray inner = blocks.get(1).getAsJsonObject().getAsJsonArray("content");
        assertEquals("saw", inner.get(0).getAsJsonObject().get("text").getAsString());
        assertEquals("image", inner.get(1).getAsJsonObject().get("type").getAsString());
        assertEquals("AQID", inner.get(1).getAsJsonObject().getAsJsonObject("source").get("data").getAsString());
    }

    @Test
    void responsesCarriesThePictureInTheFunctionCallOutput() {
        List<JsonObject> out = wire(Api.RESPONSES, true, HAVE_P1, new ConvoState.Msg.User("go"), calls("a"),
                withPicture("a", "saw"));
        JsonArray output = out.get(out.size() - 1).getAsJsonArray("output");
        assertEquals("input_text", output.get(0).getAsJsonObject().get("type").getAsString());
        assertEquals("data:image/png;base64,AQID", output.get(1).getAsJsonObject().get("image_url").getAsString());
    }

    @Test
    void chatFollowsTheRunWithAUserMessageAndNeverEndsUpWithTwoUsersInARow() {
        LlmEndpoint endpoint = endpoint(Api.CHAT, true);
        LlmProvider provider = LlmProvider.of(endpoint.compat());
        // 带图的结果后面紧跟一条 user(运行期状态块之类)
        List<ConvoState.Msg> history = List.of(new ConvoState.Msg.User("go"), calls("a"), withPicture("a", "saw"),
                new ConvoState.Msg.User("<runtime_state/>"));

        List<JsonObject> wire = WireHistory.of(ProtocolView.forWire(history), provider, endpoint, HAVE_P1);
        JsonArray sent = provider.buildRequestBody(endpoint.model(), "sys", wire, new JsonArray(), RequestOptions.NONE,
                null).getAsJsonArray("messages");

        assertEquals(List.of("system", "user", "assistant", "tool", "user"), roles(sent));
        JsonArray last = sent.get(4).getAsJsonObject().getAsJsonArray("content");
        assertEquals("image_url", last.get(1).getAsJsonObject().get("type").getAsString());
        assertEquals("<runtime_state/>", last.get(2).getAsJsonObject().get("text").getAsString(), "图在前、字在后");
    }

    @Test
    void aModelThatTakesNoImagesGetsOneLineInsteadAndNoPicture() {
        for (Api api : List.of(Api.CHAT, Api.RESPONSES, Api.ANTHROPIC)) {
            List<JsonObject> out = wire(api, false, HAVE_P1, new ConvoState.Msg.User("go"), calls("a"),
                    withPicture("a", "saw"));
            String sent = out.toString();
            assertTrue(sent.contains("saw\\n(tool image omitted: model does not support images)"), api + ": " + sent);
            assertFalse(sent.contains("image_url") || sent.contains("input_image") || sent.contains("\"image\""), api + ": " + sent);
        }
    }

    @Test
    void aPictureWhoseBytesAreGoneBecomesOneLineAndTheRequestStillBuilds() {
        for (Api api : List.of(Api.CHAT, Api.RESPONSES, Api.ANTHROPIC)) {
            List<JsonObject> out = wire(api, true, Pictures.NONE, new ConvoState.Msg.User("go"), calls("a"),
                    withPicture("a", "saw"));
            String sent = out.toString();
            assertTrue(sent.contains("saw\\n(tool image omitted: the picture is no longer available)"), api + ": " + sent);
            assertFalse(sent.contains("image_url") || sent.contains("input_image") || sent.contains("\"image\""), api + ": " + sent);
        }
    }

    @Test
    void theModelReadsTheEnvelopesMessageAndNothingElse() {
        String receipt = "{\"success\":true,\"message\":\"ok\",\"data\":{\"returned\":[1,2,3]}}";
        for (Api api : List.of(Api.CHAT, Api.RESPONSES, Api.ANTHROPIC)) {
            String sent = wire(api, true, Pictures.NONE, new ConvoState.Msg.User("go"), calls("a", "b"),
                    new ConvoState.Msg.Tool("a", receipt), new ConvoState.Msg.Tool("b", "skill body, not an envelope"))
                    .toString();
            assertTrue(sent.contains("ok") && sent.contains("skill body, not an envelope"), sent);
            assertFalse(sent.contains("returned"), api + ": " + sent);
        }
    }

    @Test
    void anthropicPutsTheOwnersPicturesInTheSameUserMessage() {
        List<JsonObject> out = wire(Api.ANTHROPIC, true, HAVE_P1, ownerWithPicture("<query>look</query>"));

        JsonArray blocks = out.getFirst().getAsJsonArray("content");
        assertEquals("text", blocks.get(0).getAsJsonObject().get("type").getAsString());
        assertEquals("image", blocks.get(1).getAsJsonObject().get("type").getAsString());
        assertEquals("AQID", blocks.get(1).getAsJsonObject().getAsJsonObject("source").get("data").getAsString());
    }

    @Test
    void responsesPutsTheOwnersPicturesInTheUserContent() {
        List<JsonObject> out = wire(Api.RESPONSES, true, HAVE_P1, ownerWithPicture("look"));

        JsonArray parts = out.getFirst().getAsJsonArray("content");
        assertEquals("input_text", parts.get(0).getAsJsonObject().get("type").getAsString());
        assertEquals("input_image", parts.get(1).getAsJsonObject().get("type").getAsString());
        assertEquals("data:image/png;base64,AQID", parts.get(1).getAsJsonObject().get("image_url").getAsString());
    }

    @Test
    void chatPutsTheOwnersPicturesInTheUserContent() {
        List<JsonObject> out = wire(Api.CHAT, true, HAVE_P1, ownerWithPicture("look"));

        JsonArray parts = out.getFirst().getAsJsonArray("content");
        assertEquals("text", parts.get(0).getAsJsonObject().get("type").getAsString());
        assertEquals("image_url", parts.get(1).getAsJsonObject().get("type").getAsString());
        assertEquals("data:image/png;base64,AQID",
                parts.get(1).getAsJsonObject().getAsJsonObject("image_url").get("url").getAsString());
    }

    @Test
    void aModelThatTakesNoImagesGetsOneLineInsteadOfTheOwnersPicture() {
        List<JsonObject> out = wire(Api.ANTHROPIC, false, HAVE_P1, ownerWithPicture("look"));

        assertEquals("look\n" + WireHistory.USER_NO_VISION, out.getFirst().get("content").getAsString());
    }

    @Test
    void aPictureOfTheOwnerWhoseBytesAreGoneBecomesOneLine() {
        List<JsonObject> out = wire(Api.CHAT, true, Pictures.NONE, ownerWithPicture("look"));

        assertEquals("look\n" + WireHistory.USER_PICTURE_GONE, out.getFirst().get("content").getAsString());
    }

    @Test
    void anImageOnlyMessageDoesNotStartWithABlankLine() {
        List<JsonObject> out = wire(Api.ANTHROPIC, false, HAVE_P1, ownerWithPicture(""));

        assertEquals(WireHistory.USER_NO_VISION, out.getFirst().get("content").getAsString());
    }

    @Test
    void theSameHistoryBuildsTheSameBytesEveryTime() {
        for (Api api : List.of(Api.CHAT, Api.RESPONSES, Api.ANTHROPIC)) {
            ConvoState.Msg[] history = {new ConvoState.Msg.User("go"), calls("a"), withPicture("a", "saw"),
                    new ConvoState.Msg.User("<runtime_state/>")};
            assertEquals(wire(api, true, HAVE_P1, history).toString(), wire(api, true, HAVE_P1, history).toString(), api.toString());
        }
    }

    private static List<String> roles(JsonArray messages) {
        List<String> roles = new java.util.ArrayList<>();
        messages.forEach(m -> roles.add(m.getAsJsonObject().get("role").getAsString()));
        return roles;
    }
}
