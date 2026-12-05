package com.dwinovo.numen.api.agent.llm;

import com.dwinovo.numen.api.agent.catalog.Api;
import com.dwinovo.numen.api.agent.catalog.ThinkingTable;
import com.dwinovo.numen.api.agent.http.CancelToken;
import com.dwinovo.numen.api.agent.provider.Compats;
import com.dwinovo.numen.api.agent.provider.ModelSpec;
import com.dwinovo.numen.api.agent.provider.RequestOptions;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.Arguments;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class BoundedReplyTest {
    @ParameterizedTest
    @MethodSource("modes")
    void budgetAndFinishReasonSurviveTheRealHttpTransport(String finish, String format) throws Exception {
        boolean declaredToggle = !format.isBlank();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicReference<JsonObject> received = new AtomicReference<>();
        server.createContext("/v1/chat/completions", exchange -> {
            received.set(JsonParser.parseString(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject());
            byte[] response = ("data: {\"choices\":[{\"delta\":{\"content\":\"checkpoint\"},\"finish_reason\":\"" + finish
                    + "\"}],\"usage\":{\"prompt_tokens\":12,\"completion_tokens\":5}}\n\ndata: [DONE]\n\n").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
            var compat = declaredToggle ? JsonParser.parseString("""
                    {"thinking_format":"qwen","reasoning_options":[{"type":"toggle"}]}
                    """.replace("qwen", format)).getAsJsonObject() : null;
            var endpoint = EndpointResolver.resolve(new ConnectionProfile("custom", "chat", "test", "test-key", base,
                    "", "medium", 64000, null, 0, compat, 16384, 20000),
                    com.dwinovo.numen.api.agent.catalog.Catalog.bundled(), "");
            var reply = NumenLlmClient.forEndpoint(endpoint).chatStreaming(
                    List.of(new ConvoState.Msg.User("summarize")), List.of(), "checkpoint", null,
                    new CancelToken(), null, 1024, com.dwinovo.numen.api.agent.catalog.ThinkingLevel.OFF).get(10, TimeUnit.SECONDS);
            assertEquals(1024, received.get().get("max_tokens").getAsInt());
            assertEquals("checkpoint", reply.turn().content());
            assertEquals(finish, reply.finishReason());
            assertEquals("length".equals(finish), reply.outputLimited());
            if (declaredToggle) assertFalse(thinking(received.get(), format));
            else assertFalse(received.get().has("enable_thinking"), "unknown capabilities must not invent protocol flags");
            NumenLlmClient.forEndpoint(endpoint).chatStreaming(List.of(new ConvoState.Msg.User("ordinary task")),
                    List.of(), "task", null, new CancelToken(), null).get(10, TimeUnit.SECONDS);
            if (declaredToggle) assertTrue(thinking(received.get(), format), "ordinary calls retain the selected level");
            else assertFalse(received.get().has("enable_thinking"));
        } finally {
            server.stop(0);
        }
    }

    static java.util.stream.Stream<Arguments> modes() {
        return java.util.stream.Stream.of("length", "stop").flatMap(finish ->
                java.util.stream.Stream.of("", "qwen", "qwen-template").map(format -> Arguments.of(finish, format)));
    }
    private static boolean thinking(JsonObject body, String format) {
        if (format.equals("qwen-template")) {
            assertFalse(body.has("enable_thinking"), "template dialect must not send the vendor top-level flag");
            return body.getAsJsonObject("chat_template_kwargs").get("enable_thinking").getAsBoolean();
        }
        assertFalse(body.has("chat_template_kwargs"));
        return body.get("enable_thinking").getAsBoolean();
    }
}
