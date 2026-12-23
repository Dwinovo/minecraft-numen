package com.dwinovo.numen.api.client.voice;

import com.dwinovo.numen.api.voice.VoiceProfile;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 一句话一次 HTTP 请求的合成服务,对着本机一个 HTTP 服务走完:发到哪、带什么、音频与报错怎么回来。 */
class HttpTtsTest {

    private HttpServer server;
    private volatile int status = 200;
    private volatile byte[] reply = new byte[0];
    /** 声明的长度比实际多出来的字节:回到一半就断。 */
    private volatile int missing;
    private volatile String path, bearer;
    private volatile JsonObject body;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            path = exchange.getRequestURI().getPath();
            bearer = exchange.getRequestHeaders().getFirst("Authorization");
            body = JsonParser.parseString(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
            exchange.sendResponseHeaders(status, reply.length + missing);
            exchange.getResponseBody().write(reply);
            exchange.getResponseBody().flush();
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    static Stream<String> services() {
        return TtsBackends.all().stream().map(TtsBackends.Entry::id).filter(id -> backend(id, "", "k") instanceof HttpTts);
    }

    private static TtsBackend backend(String id, String url, String key) {
        JsonObject voice = new JsonObject();
        voice.addProperty("backend", id);
        voice.addProperty("url", url);
        voice.addProperty("voice", id.equals("deepseek") ? "" : "v");
        return new SpokenVoice(VoiceProfile.read(voice.toString()), key).createBackend();
    }

    /** 地址不写 scheme:本机的服务照样连得上。 */
    private byte[] say(String id, String key) throws Exception {
        return backend(id, "127.0.0.1:" + server.getAddress().getPort(), key).synthesize("你好").get(10, TimeUnit.SECONDS);
    }

    @ParameterizedTest
    @MethodSource("services")
    void aRefusalShowsTheVendorsOwnWords(String id) {
        status = 401;
        reply = "{\"error\":{\"code\":\"401\",\"message\":\"Invalid API Key\"}}".getBytes(StandardCharsets.UTF_8);
        VoiceError e = VoiceError.fromError(assertThrows(ExecutionException.class, () -> say(id, "secret")));
        assertEquals(VoiceError.HTTP, e.code());
        assertEquals("401", e.arg(1));
        assertEquals("Invalid API Key", e.arg(2));
    }

    @ParameterizedTest
    @MethodSource("services")
    void anAddressThatIsNotOneIsReportedNotThrown(String id) {
        assertTrue(backend(id, "my server", "k").synthesize("你好").isCompletedExceptionally());
    }

    @Test
    void aServiceThatAnswersInWavIsPassedOnAsItIs() throws Exception {
        reply = WavCodec.encodeMono16(new byte[]{1, 0, 2, 0}, 16_000);
        for (String id : List.of(VoiceProfile.DEFAULT_BACKEND, "fish_audio", "gpt_sovits")) {
            assertArrayEquals(reply, say(id, "secret"), id);
        }
    }

    @Test
    void deepseekSendsTextVoiceAndFormatAndWrapsThePcm() throws Exception {
        reply = new byte[]{1, 0, 2, 0};
        PcmAudio audio = WavCodec.decode(say("deepseek", "secret"));
        assertEquals("/v1/tools/tts", path);
        assertEquals("Bearer secret", bearer);
        assertEquals("{\"text\":\"你好\",\"voice_id\":\"stella\",\"format\":\"pcm\"}", body.toString());
        assertEquals(24_000, audio.sampleRate());
        assertArrayEquals(reply, audio.data());
    }

    @Test
    void audioCutOffHalfwayIsAFailureNotHalfASentence() {
        reply = new byte[]{1, 0, 2, 0};
        missing = 100;
        assertThrows(ExecutionException.class, () -> say("deepseek", "secret"));
    }

    @Test
    void aMissingKeyIsSaidWithoutSendingAnything() {
        VoiceError e = VoiceError.fromError(assertThrows(ExecutionException.class, () -> say("deepseek", " ")));
        assertEquals(VoiceError.NO_KEY, e.code());
        assertEquals("DeepSeek", e.arg(0));
        assertEquals(null, path);
    }
}
