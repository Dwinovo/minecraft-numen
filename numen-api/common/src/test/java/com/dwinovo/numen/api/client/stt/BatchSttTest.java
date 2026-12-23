package com.dwinovo.numen.api.client.stt;

import com.dwinovo.numen.api.client.voice.VoiceError;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 整段上传的一次会话,对着本机一个 HTTP 服务走完:发到哪、带什么钥匙、结果与报错怎么回来。 */
class BatchSttTest {

    private HttpServer server;
    private volatile int status = 200;
    private volatile String reply = "";
    private volatile String path, apiKey, bearer;
    private volatile byte[] body = new byte[0];
    /** 服务端收到请求后等它放行才回。 */
    private final CountDownLatch gate = new CountDownLatch(1);
    private final CountDownLatch arrived = new CountDownLatch(1);

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            path = exchange.getRequestURI().getPath();
            apiKey = exchange.getRequestHeaders().getFirst("api-key");
            bearer = exchange.getRequestHeaders().getFirst("Authorization");
            body = exchange.getRequestBody().readAllBytes();
            arrived.countDown();
            try {
                gate.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            byte[] out = reply.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, out.length);
            exchange.getResponseBody().write(out);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    /** 地址不写 scheme:本机的服务照样连得上。 */
    private SttSession open(String backend, CompletableFuture<String> result) {
        SttSession session = SttBackends.find(backend).maker()
                .make("127.0.0.1:" + server.getAddress().getPort(), "secret", "some-model")
                .open(new SttListener() {
                    @Override public void onFinal(String text) { result.complete(text); }

                    @Override public void onError(Throwable error) { result.completeExceptionally(error); }
                });
        session.feed(new byte[3200]);
        return session;
    }

    private String say(String backend) throws Exception {
        CompletableFuture<String> result = new CompletableFuture<>();
        gate.countDown();
        open(backend, result).finish();
        return result.get(10, TimeUnit.SECONDS);
    }

    private VoiceError fail(String backend) {
        return VoiceError.fromError(assertThrows(ExecutionException.class, () -> say(backend)));
    }

    @Test
    void whisperUploadsAFileAndReadsText() throws Exception {
        reply = "{\"text\":\" 你好 \"}";
        assertEquals("你好", say("whisper-http"));
        assertEquals("/v1/audio/transcriptions", path);
        assertEquals("Bearer secret", bearer);
        assertEquals(List.of("model", "file"), fields());
    }

    @Test
    void deepseekUploadsTheFileAndNoModel() throws Exception {
        reply = "{\"request_id\":\"req_1\",\"text\":\" 你好 \",\"duration_ms\":3200}";
        assertEquals("你好", say("deepseek"));
        assertEquals("/v1/tools/asr", path);
        assertEquals("Bearer secret", bearer);
        assertEquals(List.of("file"), fields());
    }

    /** 上传的表单里有哪几个字段,按先后。 */
    private List<String> fields() {
        String form = new String(body, StandardCharsets.ISO_8859_1);
        assertTrue(form.contains("filename=\"audio.wav\"\r\nContent-Type: audio/wav\r\n\r\nRIFF"), form);
        return Pattern.compile("form-data; name=\"(\\w+)\"").matcher(form).results().map(m -> m.group(1)).toList();
    }

    @Test
    void stepfunReadsTheDoneEvent() throws Exception {
        reply = "data: {\"type\":\"transcript.text.delta\",\"delta\":\"你\"}\n\n"
                + "data: {\"type\":\"transcript.text.done\",\"text\":\"你好\"}\n\n";
        assertEquals("你好", say("stepfun-asr"));
        assertEquals("/v1/audio/asr/sse", path);
        assertEquals("Bearer secret", bearer);
    }

    @Test
    void mimoSendsTheRecordingAsAChatMessage() throws Exception {
        reply = "{\"id\":\"1\",\"object\":\"chat.completion\",\"choices\":[{\"finish_reason\":\"stop\",\"index\":0,"
                + "\"message\":{\"role\":\"assistant\",\"content\":\"你好\"}}],\"usage\":{\"seconds\":1}}";
        assertEquals("你好", say("mimo-asr"));
        assertEquals("/v1/chat/completions", path);
        assertEquals("secret", apiKey);
        assertTrue(new String(body, StandardCharsets.UTF_8).contains("data:audio/wav;base64,UklGR"));   // "RIF" 打头
    }

    @ParameterizedTest
    @ValueSource(strings = {"whisper-http", "stepfun-asr", "mimo-asr", "deepseek"})
    void aRefusalShowsTheVendorsOwnWords(String backend) {
        status = 401;
        reply = "{\"error\":{\"code\":\"401\",\"message\":\"Invalid API Key\"}}";
        VoiceError e = fail(backend);
        assertEquals(VoiceError.HTTP, e.code());
        assertEquals("401", e.arg(1));
        assertEquals("Invalid API Key", e.arg(2));
    }

    @ParameterizedTest
    @ValueSource(strings = {"whisper-http", "stepfun-asr", "mimo-asr", "deepseek"})
    void aPageThatIsNotAReplyIsAnErrorNotATranscript(String backend) {
        reply = "<html>welcome</html>";
        assertEquals(VoiceError.REPLY_BAD, fail(backend).code());
    }

    @Test
    void aCancelledSessionSaysNothing() throws Exception {
        CompletableFuture<String> result = new CompletableFuture<>();
        reply = "{\"text\":\"你好\"}";
        SttSession cancelled = open("whisper-http", result);
        cancelled.finish();
        assertTrue(arrived.await(10, TimeUnit.SECONDS));
        cancelled.cancel();
        assertEquals("你好", say("whisper-http"), "后一次照常出结果");
        assertFalse(result.isDone(), "取消了的那次不出结果也不报错");
    }

    @Test
    void anAddressThatIsNotOneIsReportedNotThrown() {
        CompletableFuture<String> result = new CompletableFuture<>();
        SttBackends.DEFAULT.maker().make("my server", "k", "m").open(new SttListener() {
            @Override public void onFinal(String text) { result.complete(text); }

            @Override public void onError(Throwable error) { result.completeExceptionally(error); }
        }).finish();
        assertTrue(result.isCompletedExceptionally());
    }
}
