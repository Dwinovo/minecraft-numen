package com.dwinovo.numen.api.agent.provider;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 工具结果带图时三种协议各自的摆法(照 pi):Anthropic 与 Responses 放进结果里,Chat 的 tool 消息只有文字,
 * 图跟在这一轮所有 tool 消息之后的一条 user 消息里;后面紧跟历史里的 user 消息时两条并成一条,图在前字在后。
 */
class ToolResultPicturesTest {

    private static final Picture PNG = new Picture("image/png", new byte[] {1, 2, 3});
    private static final String PNG_B64 = Base64.getEncoder().encodeToString(PNG.data());
    private static final Picture WEBP = new Picture("image/webp", new byte[] {9, 8});

    private static final AnthropicProvider ANTHROPIC = new AnthropicProvider(new AnthropicCompat(false, true));
    private static final OpenAIResponsesProvider RESPONSES = new OpenAIResponsesProvider(new ResponsesCompat(true));
    private static final OpenAIProvider CHAT = Wire.chat();

    private static ToolResult withPictures(String id, String text, Picture... pictures) {
        return new ToolResult(id, text, List.of(pictures));
    }

    private static JsonObject json(String raw) {
        return Wire.json(raw);
    }

    // ---- Anthropic ----

    @Test
    void anthropicPutsTheImageBlocksInsideTheToolResult() {
        List<JsonObject> out = ANTHROPIC.buildToolResultMessages(List.of(withPictures("tu1", "saw a tree", PNG)));
        assertEquals(List.of(json("""
                {"role":"user","content":[{"type":"tool_result","tool_use_id":"tu1","content":[
                  {"type":"text","text":"saw a tree"},
                  {"type":"image","source":{"type":"base64","media_type":"image/png","data":"%s"}}]}]}
                """.formatted(PNG_B64))), out);
    }

    @Test
    void anthropicPutsTheWholeRunInOneUserMessageAndOnlyTheResultWithAPictureGetsAnArray() {
        List<JsonObject> out = ANTHROPIC.buildToolResultMessages(List.of(
                ToolResult.text("a", "plain"), withPictures("b", "pic", WEBP)));
        assertEquals(List.of(json("""
                {"role":"user","content":[
                  {"type":"tool_result","tool_use_id":"a","content":"plain"},
                  {"type":"tool_result","tool_use_id":"b","content":[{"type":"text","text":"pic"},
                    {"type":"image","source":{"type":"base64","media_type":"image/webp","data":"%s"}}]}]}
                """.formatted(Base64.getEncoder().encodeToString(WEBP.data())))), out);
    }

    @Test
    void anthropicSendsNoIsErrorSoAFailedResultNeedsNoSplit() {
        // 我们从不写 is_error,所以 Anthropic"错误结果里不许有图"的限制碰不到;失败的信封也没有图(ToolOutcome.failure 不带图)
        JsonObject block = ANTHROPIC.buildToolResultMessages(List.of(ToolResult.text("a", "failed: no")))
                .get(0).getAsJsonArray("content").get(0).getAsJsonObject();
        assertFalse(block.has("is_error"));
    }

    // ---- Responses ----

    @Test
    void responsesPutsInputImagesInTheFunctionCallOutput() {
        List<JsonObject> out = RESPONSES.buildToolResultMessages(List.of(
                ToolResult.text("c0", "plain"), withPictures("c1", "saw a tree", PNG, WEBP)));
        assertEquals(List.of(
                json("{\"type\":\"function_call_output\",\"call_id\":\"c0\",\"output\":\"plain\"}"),
                json("""
                        {"type":"function_call_output","call_id":"c1","output":[
                          {"type":"input_text","text":"saw a tree"},
                          {"type":"input_image","detail":"auto","image_url":"data:image/png;base64,%s"},
                          {"type":"input_image","detail":"auto","image_url":"data:image/webp;base64,%s"}]}
                        """.formatted(PNG_B64, Base64.getEncoder().encodeToString(WEBP.data())))), out);
    }

    // ---- Chat ----

    @Test
    void chatKeepsToolMessagesTextOnlyAndFollowsTheRunWithOneUserMessageOfImages() {
        List<JsonObject> out = CHAT.buildToolResultMessages(List.of(
                withPictures("c1", "first", PNG), ToolResult.text("c2", "second"), withPictures("c3", "third", WEBP)));
        assertEquals(List.of(
                json("{\"role\":\"tool\",\"tool_call_id\":\"c1\",\"content\":\"first\"}"),
                json("{\"role\":\"tool\",\"tool_call_id\":\"c2\",\"content\":\"second\"}"),
                json("{\"role\":\"tool\",\"tool_call_id\":\"c3\",\"content\":\"third\"}"),
                json("""
                        {"role":"user","content":[{"type":"text","text":"Attached image(s) from tool result:"},
                          {"type":"image_url","image_url":{"url":"data:image/png;base64,%s"}},
                          {"type":"image_url","image_url":{"url":"data:image/webp;base64,%s"}}]}
                        """.formatted(PNG_B64, Base64.getEncoder().encodeToString(WEBP.data())))), out);
    }

    @Test
    void chatWithoutPicturesAddsNoUserMessage() {
        List<JsonObject> out = CHAT.buildToolResultMessages(List.of(ToolResult.text("c1", "x")));
        assertEquals(List.of(json("{\"role\":\"tool\",\"tool_call_id\":\"c1\",\"content\":\"x\"}")), out);
    }

    @Test
    void aUserMessageRightAfterAPictureCarrierIsMergedIntoItImagesFirst() {
        List<JsonObject> messages = new ArrayList<>(CHAT.buildToolResultMessages(List.of(withPictures("c1", "r", PNG))));
        messages.add(CHAT.buildUserMessage("<runtime_state/>"));

        JsonArray wire = Wire.body(CHAT, Wire.PLAIN, null, messages, RequestOptions.NONE).getAsJsonArray("messages");

        assertEquals(2, wire.size(), "tool message plus ONE user message");
        assertEquals("tool", wire.get(0).getAsJsonObject().get("role").getAsString());
        assertEquals(json("""
                {"role":"user","content":[{"type":"text","text":"Attached image(s) from tool result:"},
                  {"type":"image_url","image_url":{"url":"data:image/png;base64,%s"}},
                  {"type":"text","text":"<runtime_state/>"}]}
                """.formatted(PNG_B64)), wire.get(1));
        assertNoAdjacentUsers(wire);
    }

    @Test
    void textOnlyHistoryIsLeftAlone() {
        List<JsonObject> messages = List.of(CHAT.buildUserMessage("a"), CHAT.buildToolResultMessages(
                List.of(ToolResult.text("c1", "r"))).get(0), CHAT.buildUserMessage("b"));
        JsonArray wire = Wire.body(CHAT, Wire.PLAIN, null, messages, RequestOptions.NONE).getAsJsonArray("messages");
        assertEquals(3, wire.size());
        assertTrue(wire.get(2).getAsJsonObject().get("content").isJsonPrimitive());
    }

    @Test
    void theSameHistoryBuildsTheSameRequestBytesEveryTime() {
        for (LlmProvider p : List.<LlmProvider>of(CHAT, RESPONSES, ANTHROPIC)) {
            String first = request(p);
            assertEquals(first, request(p), p.getClass().getSimpleName());
        }
    }

    private static String request(LlmProvider p) {
        List<JsonObject> messages = new ArrayList<>(List.of(p.buildUserMessage("look")));
        messages.addAll(p.buildToolResultMessages(List.of(withPictures("c1", "saw", PNG))));
        messages.add(p.buildUserMessage("<runtime_state/>"));
        return Wire.body(p, Wire.PLAIN, "sys", messages, RequestOptions.NONE).toString();
    }

    private static void assertNoAdjacentUsers(JsonArray wire) {
        String previous = "";
        for (var m : wire) {
            String role = m.getAsJsonObject().get("role").getAsString();
            assertFalse(role.equals("user") && previous.equals("user"), "two adjacent user messages");
            previous = role;
        }
    }
}
