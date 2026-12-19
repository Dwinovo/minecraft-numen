package com.dwinovo.numen.api.client.stt;

import com.dwinovo.numen.api.client.voice.VoiceError;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * DeepSeek 语音识别(ASR):{@code POST {base}/v1/tools/asr},multipart/form-data 上传整段 WAV(只有 {@code file} 字段),
 * Bearer 鉴权,响应 {@code {"request_id":"...","text":"...","duration_ms":1234}}。
 *
 * <p>只要一把 API key:接口没有模型参数,预设里的模型 id 只是占位、不会上传;Base URL 留空用官方入口
 * ({@value #DEFAULT_BASE})。接口收 16 位 PCM WAV 或 Ogg Opus,
 * WAV 采样率 8000–48000 Hz;上限 8 MiB、120 秒,上传须在 10 分钟窗口内完成。我们的采集格式(16k/16bit/单声道,
 * {@link SttAudio#FORMAT})与录音上限(60 秒,见 {@link MicrophoneManager})都在限制之内,
 * {@link SttAudio#pcmToWav} 的产出直接可用。错误状态为 400/408/413/429/503/504,原话交给 {@link VoiceError#http}。
 *
 * <p>非流式:会话缓冲 PCM,{@link SttSession#finish} 时打包上传,结果只走 {@link SttListener#onFinal}。
 * URL 组装与 whisper-http 同一套宽容规则;读不懂的响应按失败报出,不当成空转写。
 */
public final class DeepSeekStt implements SttBackend {
    /** 界面上说的服务名(商标,不翻译)。 */
    private static final String SERVICE = "DeepSeek ASR";

    private static final String SUFFIX = "/tools/asr";
    /** 缺省官方入口。 */
    public static final String DEFAULT_BASE = "https://api.deepseek.com";
    /** 设置表单模型栏的占位 id;DeepSeek ASR 接口没有模型参数,不会发给服务端。 */
    public static final String DEFAULT_MODEL = "deepseek-asr";

    private static final HttpClient CLIENT = HttpClient.newBuilder()
            // 明文 http 下 JDK 默认发 h2c 升级头,自建服务端(Uvicorn 等)刷警告;钉死 1.1。
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(60);

    private final String url;
    private final String apiKey;

    public DeepSeekStt(String baseUrl, String apiKey) {
        this.url = composeUrl(baseUrl);
        this.apiKey = apiKey == null ? "" : apiKey.strip();
    }

    /** 宽容拼 URL:留空用缺省;补 scheme;去尾斜杠;已带 /tools/asr 直接用;带 /v1 只补后半;否则补 /v1/tools/asr。 */
    static String composeUrl(String base) {
        String b = base == null ? "" : base.strip();
        if (b.isEmpty()) {
            b = DEFAULT_BASE;
        }
        if (!b.contains("://")) {
            b = "https://" + b;
        }
        if (b.endsWith("/")) {
            b = b.substring(0, b.length() - 1);
        }
        if (b.endsWith(SUFFIX)) {
            return b;
        }
        if (b.endsWith("/v1")) {
            return b + SUFFIX;
        }
        return b + "/v1" + SUFFIX;
    }

    @Override
    public SttSession open(SttListener listener) {
        return new BatchSession(listener);
    }

    @Override
    public String describe() {
        return "deepseek-asr(" + url + ")";
    }

    /** 缓冲整段 PCM,finish 时打包为 WAV 一次性上传。 */
    private final class BatchSession implements SttSession {

        private final SttListener listener;
        private final ByteArrayOutputStream pcm = new ByteArrayOutputStream();
        private volatile boolean cancelled;

        BatchSession(SttListener listener) {
            this.listener = listener;
        }

        @Override
        public void feed(byte[] chunk) {
            if (!cancelled) {
                pcm.write(chunk, 0, chunk.length);
            }
        }

        @Override
        public void cancel() {
            cancelled = true;
        }

        @Override
        public void finish() {
            if (cancelled) {
                return;
            }
            if (apiKey.isBlank()) {
                listener.onError(VoiceError.of(VoiceError.NO_KEY, SERVICE));
                return;
            }
            byte[] wav;
            try {
                wav = SttAudio.pcmToWav(pcm.toByteArray());
            } catch (Exception e) {
                listener.onError(e);
                return;
            }
            String boundary = "----numen" + Long.toHexString(System.identityHashCode(this));
            byte[] body = Multipart.buildFileOnly(boundary, "audio.wav", wav);
            HttpRequest request;
            try {
                request = HttpRequest.newBuilder()
                        .uri(URI.create(url))
                        .timeout(REQUEST_TIMEOUT)
                        .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                        .header("Authorization", "Bearer " + apiKey)
                        .POST(HttpRequest.BodyPublishers.ofByteArray(body))
                        .build();
            } catch (RuntimeException e) {
                listener.onError(e);
                return;
            }
            CLIENT.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                    .thenAccept(resp -> {
                        if (cancelled) {
                            return;
                        }
                        if (resp.statusCode() / 100 != 2) {
                            listener.onError(VoiceError.http(SERVICE, resp.statusCode(), brief(resp.body())));
                            return;
                        }
                        String text;
                        try {
                            text = parseText(resp.body());
                        } catch (VoiceError e) {
                            listener.onError(e);
                            return;
                        }
                        listener.onFinal(text);
                    })
                    .exceptionally(t -> {
                        if (!cancelled) {
                            listener.onError(t);
                        }
                        return null;
                    });
        }
    }

    /**
     * 严格读 {@code {"text":"..."}}:不是 JSON、不是对象、缺 {@code text} 或 {@code text} 不是字符串都报错,
     * 不把错误响应当成空转写;成功时去掉首尾空白。
     */
    static String parseText(String body) {
        JsonElement root;
        try {
            root = JsonParser.parseString(body);
        } catch (RuntimeException e) {
            throw VoiceError.of(e, VoiceError.REPLY_BAD, SERVICE, "response is not JSON: " + brief(body));
        }
        if (root == null || !root.isJsonObject()) {
            throw VoiceError.of(VoiceError.REPLY_BAD, SERVICE, "response is not a JSON object: " + brief(body));
        }
        JsonElement text = root.getAsJsonObject().get("text");
        if (text == null) {
            throw VoiceError.of(VoiceError.REPLY_MISSING, SERVICE, "text");
        }
        if (!text.isJsonPrimitive() || !text.getAsJsonPrimitive().isString()) {
            throw VoiceError.of(VoiceError.REPLY_BAD, SERVICE, "text is not a string");
        }
        return text.getAsString().strip();
    }

    private static String brief(String body) {
        String s = body == null ? "" : body.strip();
        return s.length() > 300 ? s.substring(0, 300) : s;
    }
}
