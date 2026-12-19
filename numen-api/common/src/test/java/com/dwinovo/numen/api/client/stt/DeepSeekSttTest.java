package com.dwinovo.numen.api.client.stt;

import com.dwinovo.numen.api.client.voice.VoiceError;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * DeepSeek ASR 的 URL 组装、请求体、严格响应解析与一次本地上传:只有 {@code file} 字段、没有 {@code model},
 * 读不懂的回应按失败报出。网络用例只连本机 JDK {@link HttpServer},不碰外网、不用真 key。
 */
class DeepSeekSttTest {

    private static final class Rec implements SttListener {
        final CountDownLatch done = new CountDownLatch(1);
        volatile String text;
        volatile Throwable error;

        @Override public void onFinal(String text) {
            this.text = text;
            done.countDown();
        }

        @Override public void onError(Throwable error) {
            this.error = error;
            done.countDown();
        }
    }

    private HttpServer server;
    private ExecutorService serverThreads;

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
        if (serverThreads != null) {
            serverThreads.shutdownNow();
            serverThreads = null;
        }
    }

    /** 在本机随机端口起一个只挂 {@code /v1/tools/asr} 的测试服务,返回 base URL。 */
    private String startServer(HttpHandler handler) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        serverThreads = Executors.newCachedThreadPool();
        server.setExecutor(serverThreads);
        server.createContext("/v1/tools/asr", handler);
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    // ---- URL 组装 ----

    @Test
    void composeUrlToleratesCommonShapes() {
        assertEquals("https://api.deepseek.com/v1/tools/asr", DeepSeekStt.composeUrl(null));
        assertEquals("https://api.deepseek.com/v1/tools/asr", DeepSeekStt.composeUrl(""));
        assertEquals("https://api.deepseek.com/v1/tools/asr", DeepSeekStt.composeUrl("api.deepseek.com"));
        assertEquals("https://api.deepseek.com/v1/tools/asr", DeepSeekStt.composeUrl("https://api.deepseek.com/"));
        assertEquals("https://api.deepseek.com/v1/tools/asr", DeepSeekStt.composeUrl("https://api.deepseek.com/v1"));
        assertEquals("https://api.deepseek.com/v1/tools/asr", DeepSeekStt.composeUrl("https://api.deepseek.com/v1/tools/asr"));
        assertEquals("https://api.deepseek.com/v1/tools/asr", DeepSeekStt.composeUrl("  https://api.deepseek.com/v1/tools/asr/  "));
        assertEquals("http://127.0.0.1:8080/v1/tools/asr", DeepSeekStt.composeUrl("http://127.0.0.1:8080"));
        assertEquals("https://x.example/v1/tools/asr", DeepSeekStt.composeUrl("https://x.example/v1/"));
    }

    // ---- 请求体 ----

    @Test
    void fileOnlyMultipartCarriesTheWavAndNoModelField() throws Exception {
        byte[] wav = SttAudio.pcmToWav(new byte[3200]);
        byte[] body = Multipart.buildFileOnly("BOUND", "audio.wav", wav);
        String text = new String(body, StandardCharsets.ISO_8859_1);
        String head = "--BOUND\r\n"
                + "Content-Disposition: form-data; name=\"file\"; filename=\"audio.wav\"\r\n"
                + "Content-Type: audio/wav\r\n\r\n";
        assertTrue(text.startsWith(head), text);
        assertFalse(text.contains("name=\"model\""), "DeepSeek 没有 model 参数");
        assertEquals(1, count(text, "Content-Disposition: form-data"), "只有 file 一个字段");
        assertEquals("RIFF", text.substring(head.length(), head.length() + 4));
        assertEquals("WAVE", text.substring(head.length() + 8, head.length() + 12));
        assertEquals(new String(wav, StandardCharsets.ISO_8859_1),
                text.substring(head.length(), head.length() + wav.length), "音频字节原样上传");
        assertTrue(text.endsWith("\r\n--BOUND--\r\n"), text);
    }

    @Test
    void whisperMultipartStillCarriesModelAndFile() throws Exception {
        byte[] wav = SttAudio.pcmToWav(new byte[3200]);
        byte[] body = Multipart.build("BOUND", "whisper-1", "audio.wav", wav);
        String text = new String(body, StandardCharsets.ISO_8859_1);
        String head = "--BOUND\r\n"
                + "Content-Disposition: form-data; name=\"model\"\r\n\r\n"
                + "whisper-1\r\n"
                + "--BOUND\r\n"
                + "Content-Disposition: form-data; name=\"file\"; filename=\"audio.wav\"\r\n"
                + "Content-Type: audio/wav\r\n\r\n";
        assertTrue(text.startsWith(head), text);
        assertEquals(new String(wav, StandardCharsets.ISO_8859_1),
                text.substring(head.length(), head.length() + wav.length));
        assertTrue(text.endsWith("\r\n--BOUND--\r\n"), text);
    }

    private static int count(String haystack, String needle) {
        int n = 0;
        for (int i = haystack.indexOf(needle); i >= 0; i = haystack.indexOf(needle, i + needle.length())) {
            n++;
        }
        return n;
    }

    // ---- 响应解析 ----

    @Test
    void parseTextReturnsTheStrippedTranscript() {
        assertEquals("上海今天天气怎么样？", DeepSeekStt.parseText(
                "{\"request_id\":\"req_1\",\"text\":\" 上海今天天气怎么样？ \",\"duration_ms\":3200}"));
    }

    @Test
    void parseTextRejectsAMissingTextField() {
        VoiceError e = assertThrows(VoiceError.class, () -> DeepSeekStt.parseText(
                "{\"request_id\":\"req_1\",\"duration_ms\":3200}"));
        assertEquals(VoiceError.REPLY_MISSING, e.code());
        assertEquals("text", e.arg(1));
    }

    @Test
    void parseTextRejectsMalformedJson() {
        VoiceError e = assertThrows(VoiceError.class, () -> DeepSeekStt.parseText("<html>bad gateway</html>"));
        assertEquals(VoiceError.REPLY_BAD, e.code());
    }

    @Test
    void parseTextRejectsNonPrimitiveOrNonStringText() {
        for (String bad : new String[]{
                "{\"text\":{\"value\":\"x\"}}",
                "{\"text\":null}",
                "{\"text\":[\"x\"]}",
                "{\"text\":123}",
                "[]"}) {
            VoiceError e = assertThrows(VoiceError.class, () -> DeepSeekStt.parseText(bad), bad);
            assertEquals(VoiceError.REPLY_BAD, e.code(), bad);
        }
    }

    // ---- 配置与错误 ----

    @Test
    void describeShowsTheEndpointAndNeverTheKey() {
        String d = new DeepSeekStt("", "sk-supersecret").describe();
        assertTrue(d.contains("https://api.deepseek.com/v1/tools/asr"), d);
        assertFalse(d.contains("sk-supersecret"), d);
        String custom = new DeepSeekStt("https://proxy.example/v1", "sk-another-secret").describe();
        assertTrue(custom.contains("https://proxy.example/v1/tools/asr"), custom);
        assertFalse(custom.contains("sk-another-secret"), custom);
    }

    @Test
    void aBlankKeyIsReportedAsNoKeyWithoutAnyRequest() throws Exception {
        // 用本机不可达端口当地址:万一没在发请求前拦住,也只会碰回环,不会连到外网
        for (String blank : new String[]{"", "   ", null}) {
            Rec rec = new Rec();
            SttSession session = new DeepSeekStt("http://127.0.0.1:1", blank).open(rec);
            session.feed(new byte[3200]);
            session.finish();
            assertTrue(rec.done.await(5, TimeUnit.SECONDS), "空 key 应当场报错");
            assertNull(rec.text);
            VoiceError err = assertInstanceOf(VoiceError.class, rec.error);
            assertEquals(VoiceError.NO_KEY, err.code());
            assertTrue(err.arg(0).contains("DeepSeek"), err.arg(0));
        }
    }

    // ---- 本机 HTTP 往返 ----

    @Test
    void uploadsAFileOnlyMultipartAndDeliversTheFinalText() throws Exception {
        AtomicReference<String> method = new AtomicReference<>();
        AtomicReference<String> path = new AtomicReference<>();
        AtomicReference<String> auth = new AtomicReference<>();
        AtomicReference<String> contentType = new AtomicReference<>();
        AtomicReference<String> body = new AtomicReference<>();
        String base = startServer(exchange -> {
            method.set(exchange.getRequestMethod());
            path.set(exchange.getRequestURI().getPath());
            auth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            contentType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.ISO_8859_1));
            byte[] reply = "{\"request_id\":\"req_1\",\"text\":\" 上海今天天气怎么样？ \",\"duration_ms\":3200}"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, reply.length);
            exchange.getResponseBody().write(reply);
            exchange.close();
        });

        Rec rec = new Rec();
        SttSession session = new DeepSeekStt(base, "sk-test").open(rec);
        session.feed(new byte[3200]);   // 100ms 的 16k/16bit/单声道 PCM
        session.finish();
        assertTrue(rec.done.await(5, TimeUnit.SECONDS), "转写回调没在 5 秒内到");
        assertNull(rec.error);
        assertEquals("上海今天天气怎么样？", rec.text, "首尾空白要去掉");

        assertEquals("POST", method.get());
        assertEquals("/v1/tools/asr", path.get());
        assertEquals("Bearer sk-test", auth.get());
        String ct = contentType.get();
        assertNotNull(ct);
        assertTrue(ct.startsWith("multipart/form-data; boundary="), ct);
        String boundary = ct.substring("multipart/form-data; boundary=".length());
        String raw = body.get();
        assertTrue(raw.startsWith("--" + boundary + "\r\n"), raw);
        assertTrue(raw.contains("Content-Disposition: form-data; name=\"file\"; filename=\"audio.wav\"\r\n"), raw);
        assertTrue(raw.contains("Content-Type: audio/wav\r\n\r\n"), raw);
        assertFalse(raw.contains("name=\"model\""), "DeepSeek 不能收到 model 字段");
        assertEquals(1, count(raw, "Content-Disposition: form-data"), "multipart 只能有 file 一个字段");
        int audioAt = raw.indexOf("\r\n\r\n") + 4;
        assertEquals("RIFF", raw.substring(audioAt, audioAt + 4), "上传的应是 WAV");
        assertEquals("WAVE", raw.substring(audioAt + 8, audioAt + 12), "上传的应是 WAV");
        assertTrue(raw.endsWith("\r\n--" + boundary + "--\r\n"), raw);
    }

    @Test
    void non2xxBecomesAnHttpErrorOnTheListener() throws Exception {
        AtomicReference<String> path = new AtomicReference<>();
        AtomicReference<String> auth = new AtomicReference<>();
        String base = startServer(exchange -> {
            path.set(exchange.getRequestURI().getPath());
            auth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            exchange.getRequestBody().readAllBytes();
            byte[] reply = "{\"error\":{\"message\":\"Too Many Requests\"}}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(429, reply.length);
            exchange.getResponseBody().write(reply);
            exchange.close();
        });

        Rec rec = new Rec();
        SttSession session = new DeepSeekStt(base, "sk-test").open(rec);
        session.feed(new byte[3200]);
        session.finish();
        assertTrue(rec.done.await(5, TimeUnit.SECONDS), "错误回调没在 5 秒内到");
        assertNull(rec.text, "非 2xx 不该有转写");
        VoiceError err = assertInstanceOf(VoiceError.class, rec.error);
        assertEquals(VoiceError.HTTP, err.code());
        assertTrue(err.arg(0).contains("DeepSeek"), err.arg(0));
        assertEquals("429", err.arg(1));
        assertTrue(err.arg(2).contains("Too Many Requests"), err.arg(2));
        assertEquals("/v1/tools/asr", path.get());
        assertEquals("Bearer sk-test", auth.get());
    }
}
