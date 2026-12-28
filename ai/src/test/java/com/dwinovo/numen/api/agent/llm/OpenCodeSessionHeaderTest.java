package com.dwinovo.numen.api.agent.llm;

import com.dwinovo.numen.api.agent.catalog.Catalog;
import com.dwinovo.numen.api.agent.catalog.ModelsDev;
import com.dwinovo.numen.api.agent.http.CancelToken;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** OpenCode Go 的对话请求把本次对话的稳定编号放在 {@code x-opencode-session} 头里发出。 */
class OpenCodeSessionHeaderTest {

    @Test
    void chatRequestsCarryTheSessionIdInTheOpenCodeHeader() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicReference<String> sessionHeader = new AtomicReference<>();
        AtomicReference<String> path = new AtomicReference<>();
        server.createContext("/", exchange -> {
            sessionHeader.set(exchange.getRequestHeaders().getFirst("x-opencode-session"));
            path.set(exchange.getRequestURI().getPath());
            byte[] body = ("data: {\"choices\":[{\"index\":0,\"delta\":{\"role\":\"assistant\","
                    + "\"content\":\"ok\"},\"finish_reason\":\"stop\"}]}\n\ndata: [DONE]\n\n")
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
            exchange.sendResponseHeaders(200, body.length);
            OutputStream out = exchange.getResponseBody();
            out.write(body);
            out.close();
            exchange.close();
        });
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            Catalog catalog = new Catalog(ModelsDev.parse("""
                    {"opencode-go":{"name":"OpenCode Go","npm":"@ai-sdk/openai-compatible",
                      "api":"https://opencode.ai/inference/go/openai/v1",
                      "models":{"kimi-k3":{"name":"Kimi K3","tool_call":true}}}}
                    """));
            ConnectionProfile profile = new ConnectionProfile("opencode-go", null, "kimi-k3", "sk-test",
                    base, null, null, 0, null, 0, null, 0, 0, false);
            LlmEndpoint endpoint = EndpointResolver.resolve(profile, catalog, "");
            NumenLlmClient.ChatResult result = NumenLlmClient.forEndpoint(endpoint).chatStreaming(
                    List.of(new ConvoState.Msg.User("hi")), Pictures.NONE, List.of(), "",
                    "companion-uuid-1", new CancelToken(), null).get(5, TimeUnit.SECONDS);

            assertEquals("ok", result.turn().content());
            assertEquals("/chat/completions", path.get());
            assertEquals("companion-uuid-1", sessionHeader.get());
        } finally {
            NumenLlmClient.reset();
            server.stop(0);
        }
    }
}
