package com.dwinovo.numen.api.client.voice;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link DeepSeekTts} 的纯函数部分(URL 组装、请求 body、响应体检查、失败通道),
 * 外加对着本机 JDK {@link HttpServer} 走一遍真实 HTTP 请求与错误映射——不连外网、不用真 key。
 *
 * <p>两件容易错的事:body 里没有模型字段(这家只有 text/voice_id/format),
 * 以及响应中途断开算失败(文档:音频开始返回后合成失败会提前结束响应)。
 */
class DeepSeekTtsTest {

    private HttpServer server;
    private ExecutorService serverThreads;
    private String base;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        serverThreads = Executors.newCachedThreadPool();
        server.setExecutor(serverThreads);
        server.start();
        base = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stop() {
        server.stop(0);
        serverThreads.shutdownNow();
    }

    // ---- URL 组装 ----

    @Test
    void composeUrlAlwaysLandsOnTheTtsEndpoint() {
        String endpoint = DeepSeekTts.DEFAULT_BASE + "/v1/tools/tts";
        assertEquals(endpoint, DeepSeekTts.composeUrl(""));
        assertEquals(endpoint, DeepSeekTts.composeUrl(null));
        assertEquals(endpoint, DeepSeekTts.composeUrl("   "));
        assertEquals(endpoint, DeepSeekTts.composeUrl("https://api.deepseek.com"));
        assertEquals(endpoint, DeepSeekTts.composeUrl("https://api.deepseek.com/"));
        assertEquals(endpoint, DeepSeekTts.composeUrl("https://api.deepseek.com/v1"));
        assertEquals(endpoint, DeepSeekTts.composeUrl("https://api.deepseek.com/v1/tools/tts"));
        assertEquals(endpoint, DeepSeekTts.composeUrl("https://api.deepseek.com/v1/tools/tts/"));
        assertEquals(endpoint, DeepSeekTts.composeUrl("api.deepseek.com"), "缺 scheme 的站点根补 https");
        assertEquals("http://localhost:8080/v1/tools/tts", DeepSeekTts.composeUrl("localhost:8080"));
    }

    // ---- 请求 body 形状 ----

    @Test
    void bodyCarriesTextVoiceAndWavWithoutAModelField() {
        JsonObject body = DeepSeekTts.buildBody("你好,我是你的同伴。", "");
        assertEquals("你好,我是你的同伴。", body.get("text").getAsString());
        assertEquals(DeepSeekTts.DEFAULT_VOICE, body.get("voice_id").getAsString());
        assertEquals("wav", body.get("format").getAsString());
        assertFalse(body.has("model"), "DeepSeek TTS 没有模型参数");
        assertEquals(3, body.size(), "只发文档里的三样:文本、音色、格式");
    }

    @Test
    void aVoiceOtherThanTheDefaultGoesOutAsWritten() {
        assertEquals("tide", DeepSeekTts.buildBody("hi", "tide").get("voice_id").getAsString());
        assertEquals("tide", DeepSeekTts.buildBody("hi", "  tide  ").get("voice_id").getAsString());
    }

    @Test
    void voiceOfBlankIsTheDefault() {
        assertEquals(DeepSeekTts.DEFAULT_VOICE, DeepSeekTts.voiceOf(null));
        assertEquals(DeepSeekTts.DEFAULT_VOICE, DeepSeekTts.voiceOf(""));
        assertEquals(DeepSeekTts.DEFAULT_VOICE, DeepSeekTts.voiceOf("   "));
        assertEquals("tide", DeepSeekTts.voiceOf(" tide "));
    }

    @Test
    void constructorFillsInTheDefaultsForBlankInputs() {
        String desc = new DeepSeekTts("", "sk-test", "").describe();
        assertTrue(desc.contains(DeepSeekTts.DEFAULT_BASE + "/v1/tools/tts"), desc);
        assertTrue(desc.contains("voice=" + DeepSeekTts.DEFAULT_VOICE), desc);
    }

    @Test
    void describeNeverLeaksTheKey() {
        String desc = new DeepSeekTts("", "sk-supersecret", "tide").describe();
        assertFalse(desc.contains("supersecret"), desc);
        assertTrue(desc.contains("voice=tide"), desc);
    }

    // ---- 失败通道(不碰网络) ----

    @Test
    void aMissingKeyFailsTheFutureWithoutSendingAnything() throws Exception {
        for (String key : new String[]{"", "   ", null}) {
            Throwable failure = failureOf(new DeepSeekTts(base, key, "").synthesize("你好"));
            VoiceError error = assertInstanceOf(VoiceError.class, failure);
            assertEquals(VoiceError.NO_KEY, error.code());
            assertEquals("DeepSeek", error.arg(0));
        }
    }

    @Test
    void aBrokenUrlFailsTheFutureInsteadOfThrowing() throws Exception {
        Throwable failure = failureOf(new DeepSeekTts("http://", "sk-test", "").synthesize("你好"));
        assertEquals(VoiceError.BAD_URL, assertInstanceOf(VoiceError.class, failure).code());
    }

    // ---- 本机 HttpServer:成功 ----

    @Test
    void successfulSynthesisPostsJsonAndReturnsTheAudioBytes() throws Exception {
        byte[] audio = {0x52, 0x49, 0x46, 0x46, 1, 2, 3, 4};
        AtomicReference<String> method = new AtomicReference<>();
        AtomicReference<String> path = new AtomicReference<>();
        AtomicReference<String> auth = new AtomicReference<>();
        AtomicReference<String> contentType = new AtomicReference<>();
        AtomicReference<String> sentBody = new AtomicReference<>();
        server.createContext("/v1/tools/tts", exchange -> {
            method.set(exchange.getRequestMethod());
            path.set(exchange.getRequestURI().getPath());
            auth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            contentType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
            sentBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            try {
                exchange.getResponseHeaders().add("Content-Type", "audio/wav");
                exchange.sendResponseHeaders(200, audio.length);
                exchange.getResponseBody().write(audio);
            } finally {
                exchange.close();
            }
        });

        byte[] got = new DeepSeekTts(base, "sk-test-key", "").synthesize("你好").get(5, TimeUnit.SECONDS);

        assertArrayEquals(audio, got);
        assertEquals("POST", method.get());
        assertEquals("/v1/tools/tts", path.get());
        assertEquals("Bearer sk-test-key", auth.get());
        assertEquals("application/json", contentType.get());
        JsonObject body = JsonParser.parseString(sentBody.get()).getAsJsonObject();
        assertEquals("你好", body.get("text").getAsString());
        assertEquals(DeepSeekTts.DEFAULT_VOICE, body.get("voice_id").getAsString());
        assertEquals("wav", body.get("format").getAsString());
        assertFalse(body.has("model"));
    }

    // ---- 本机 HttpServer:非 2xx ----

    @Test
    void aNon2xxResponseKeepsTheStatusAndTheVendorsWords() throws Exception {
        byte[] reply = "{\"error\":{\"message\":\"Too many concurrent requests\"}}"
                .getBytes(StandardCharsets.UTF_8);
        server.createContext("/v1/tools/tts", exchange -> {
            try {
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(429, reply.length);
                exchange.getResponseBody().write(reply);
            } finally {
                exchange.close();
            }
        });

        Throwable failure = failureOf(new DeepSeekTts(base, "sk-test-key", "").synthesize("你好"));

        VoiceError error = assertInstanceOf(VoiceError.class, failure);
        assertEquals(VoiceError.HTTP, error.code());
        assertEquals("DeepSeek", error.arg(0));
        assertEquals("429", error.arg(1));
        assertEquals("Too many concurrent requests", error.arg(2));
    }

    // ---- 本机 HttpServer:音频返到一半断了 ----

    @Test
    void aResponseThatBreaksMidAudioFailsInsteadOfReturningHalfAWav() throws Exception {
        // 声明 100 字节只写 10 字节:响应中途断开,不能把半段 WAV 当成功交出去
        server.createContext("/v1/tools/tts", exchange -> {
            exchange.sendResponseHeaders(200, 100);
            OutputStream out = exchange.getResponseBody();
            out.write(new byte[]{0x52, 0x49, 0x46, 0x46, 1, 2, 3, 4, 5, 6});
            out.flush();
            exchange.close();
        });

        Throwable failure = failureOf(new DeepSeekTts(base, "sk-test-key", "").synthesize("你好"));
        assertTrue(failure instanceof IOException || failure instanceof VoiceError, failure.toString());
    }

    // ---- 纯函数:响应体检查 ----

    @Test
    void anEmptyBodyIsNoAudio() {
        assertEquals(VoiceError.EMPTY_AUDIO,
                assertThrows(VoiceError.class, () -> DeepSeekTts.audioOf(new byte[0], 0)).code());
        assertEquals(VoiceError.EMPTY_AUDIO,
                assertThrows(VoiceError.class, () -> DeepSeekTts.audioOf(null, -1)).code());
    }

    @Test
    void aBodyShorterThanItsDeclaredLengthIsTruncatedAndRejected() {
        VoiceError error = assertThrows(VoiceError.class,
                () -> DeepSeekTts.audioOf(new byte[]{1, 2, 3}, 10));
        assertEquals(VoiceError.REPLY_BAD, error.code());
        assertEquals("DeepSeek", error.arg(0));
        assertTrue(error.arg(1).contains("truncated"), error.arg(1));
    }

    /** future 以什么失败结束(剥掉组合 future 包的那层 CompletionException);5 秒内没结束算失败。 */
    private static Throwable failureOf(CompletableFuture<byte[]> future) throws Exception {
        Throwable err = future.handle((value, error) -> error).get(5, TimeUnit.SECONDS);
        assertNotNull(err, "synthesis should have failed");
        while (err instanceof CompletionException && err.getCause() != null) {
            err = err.getCause();
        }
        return err;
    }
}
