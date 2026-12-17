package com.dwinovo.numen.api.client.stt;

import com.dwinovo.numen.api.client.voice.VoiceError;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;

/**
 * 小米 MiMo 语音识别({@code mimo-v2.5-asr}):{@code POST {base}/v1/chat/completions},
 * 走 chat.completions 的 JSON 协议——整段 WAV 的 data URL 放进 user 消息的
 * {@code input_audio},鉴权头是 {@code api-key}(不是 Bearer),回应取
 * {@code choices[0].message.content}。
 *
 * <p>批量:会话缓冲 PCM,{@link SttSession#finish} 时裹成 WAV 上传,结果只走
 * {@link SttListener#onFinal}。不传 {@code asr_options.language},交给服务端自动检测。
 */
public final class MimoStt implements SttBackend {
    /** 界面上说的服务名(商标,不翻译)。 */
    private static final String SERVICE = "MiMo ASR";
    private static final String SUFFIX = "/chat/completions";
    public static final String DEFAULT_BASE = "https://api.xiaomimimo.com";

    private static final HttpClient CLIENT = HttpClient.newBuilder()
            // 明文 http 下 JDK 默认发 h2c 升级头,自建服务端(Uvicorn 等)刷警告;钉死 1.1。
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(60);

    private final String url;
    private final String apiKey;
    private final String model;

    public MimoStt(String baseUrl, String apiKey, String model) {
        this.url = composeUrl(baseUrl);
        this.apiKey = apiKey == null ? "" : apiKey;
        this.model = model == null ? "" : model;
    }

    /** 宽容拼 URL,与 whisper-http 同规则:留空用缺省;补 scheme;去尾斜杠;
     *  已带完整路径直接用;带 /v1 只补后半;否则补 /v1/chat/completions。 */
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
        return "mimo-asr(" + url + ", model=" + model + ")";
    }

    /** 组装请求体:WAV 的 data URL 放进 user 消息的 input_audio。language 不发,交给服务端自检
     *  (硬写 zh 会把说英文的主人转坏)。 */
    static JsonObject buildBody(byte[] wav, String model) {
        JsonObject inputAudio = new JsonObject();
        inputAudio.addProperty("data", "data:audio/wav;base64,"
                + Base64.getEncoder().encodeToString(wav));
        JsonObject part = new JsonObject();
        part.addProperty("type", "input_audio");
        part.add("input_audio", inputAudio);
        JsonArray content = new JsonArray();
        content.add(part);
        JsonObject message = new JsonObject();
        message.addProperty("role", "user");
        message.add("content", content);
        JsonArray messages = new JsonArray();
        messages.add(message);
        JsonObject body = new JsonObject();
        body.addProperty("model", model);
        body.add("messages", messages);
        return body;
    }

    /**
     * 从 chat.completion 回应里取转写。失败方向与豆包/阶跃同一条纪律:读不懂只能往
     * "出错"倒,不能悄悄变成一句空转写——非 JSON、200 里带 error、缺字段都报错。
     */
    static String parseTranscript(String body) {
        JsonObject root;
        try {
            root = JsonParser.parseString(body).getAsJsonObject();
        } catch (RuntimeException e) {
            throw VoiceError.of(e, VoiceError.REPLY_BAD, SERVICE, "response is not JSON");
        }
        if (root.has("error") && !root.get("error").isJsonNull()) {
            throw VoiceError.of(VoiceError.API, SERVICE, brief(root.get("error").toString()));
        }
        JsonElement content = null;
        JsonElement choices = root.get("choices");
        if (choices != null && choices.isJsonArray() && !choices.getAsJsonArray().isEmpty()) {
            JsonElement first = choices.getAsJsonArray().get(0);
            if (first.isJsonObject()) {
                JsonElement message = first.getAsJsonObject().get("message");
                if (message != null && message.isJsonObject()) {
                    content = message.getAsJsonObject().get("content");
                }
            }
        }
        if (content == null || content.isJsonNull()) {
            throw VoiceError.of(VoiceError.REPLY_MISSING, SERVICE, "choices[0].message.content");
        }
        if (!content.isJsonPrimitive() || !content.getAsJsonPrimitive().isString()) {
            throw VoiceError.of(VoiceError.REPLY_BAD, SERVICE, "choices[0].message.content is not text");
        }
        return content.getAsString().strip();
    }

    private static String brief(String s) {
        String body = s == null ? "" : s.strip();
        return body.length() > 300 ? body.substring(0, 300) : body;
    }

    /** 缓冲整段 PCM,finish 时裹成 WAV 一次性上传。 */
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
            JsonObject payload;
            try {
                payload = buildBody(SttAudio.pcmToWav(pcm.toByteArray()), model);
            } catch (Exception e) {
                listener.onError(e);
                return;
            }
            HttpRequest request;
            try {
                request = HttpRequest.newBuilder()
                        .uri(URI.create(url))
                        .timeout(REQUEST_TIMEOUT)
                        .header("Content-Type", "application/json")
                        .header("api-key", apiKey)
                        .POST(HttpRequest.BodyPublishers.ofString(
                                payload.toString(), StandardCharsets.UTF_8))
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
                            listener.onError(VoiceError.http(SERVICE, resp.statusCode(),
                                    brief(resp.body())));
                            return;
                        }
                        try {
                            listener.onFinal(parseTranscript(resp.body()));
                        } catch (VoiceError e) {
                            listener.onError(e);
                        }
                    })
                    .exceptionally(err -> {
                        if (!cancelled) {
                            listener.onError(err);
                        }
                        return null;
                    });
        }
    }
}
