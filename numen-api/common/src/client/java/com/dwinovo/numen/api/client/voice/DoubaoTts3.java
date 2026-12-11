package com.dwinovo.numen.api.client.voice;

import com.google.gson.JsonObject;

import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * 豆包(火山引擎)语音合成 3.0：{@code POST {base}/api/v3/text-to-speech/{音色 ID}/streaming}。
 *
 * <p>它和 {@link DoubaoTts}(1.0/2.0 那一代)是两套接口:站点不同、音色写在路径里、不带资源 ID 的头、
 * 回应的事件格式也不同,所以各是各的后端。两代的音色不通用——3.0 的音色只能走这里。
 *
 * <p>音频取 {@code pcm}(服务端默认是 {@code mp3},JDK 没有 mp3 解码器),裸 PCM 交给
 * {@link WavCodec#encodeMono16} 补头。
 *
 * <p><b>回应是一行一个 JSON 对象</b>,每行的 {@code event} 说它是什么:{@code audio} 带 base64 音频分片,
 * {@code final} 是收尾,{@code error} 带 {@code error.code} 与 {@code error.message};其余
 * ({@code ready}、{@code alignment})与出声无关,跳过。请求被拒时(没开通、欠费、音色无权)HTTP 状态码不是 2xx,
 * 回应体是同一种 {@code error} 对象。
 *
 * <p>端点文档：<a href="https://docs.volcengine.com/docs/doubao-voice/seed-tts-3-0-http-streaming">语音合成 3.0 HTTP 流式接口</a>
 *
 * <p>字段映射:{@code apiKey}={@code X-Api-Key}(控制台 &gt; API Key 管理,和 2.0 是同一把)、
 * {@code model}={@code model_id}(空则 {@value #DEFAULT_MODEL})、{@code voice}=路径里的音色 ID。
 */
public final class DoubaoTts3 implements TtsBackend {
    /** 界面上说的服务名(商标,不翻译)。 */
    private static final String SERVICE = "Doubao TTS 3.0";

    private static final String PREFIX = "/api/v3/text-to-speech";
    private static final String SUFFIX = "/streaming";

    /** 缺省端点——火山引擎语音(北京)。 */
    public static final String DEFAULT_BASE = "https://voice.cn-beijing.volces.com";

    /** 缺省模型。 */
    public static final String DEFAULT_MODEL = "doubao-seed-tts-3.0";

    /** 采样率:与 {@link DoubaoTts} 同取 24k,落在 WavCodec 支持的区间内。 */
    static final int SAMPLE_RATE = 24_000;

    private final String url;
    private final String apiKey;
    private final String model;
    private final String voice;

    /**
     * @param baseUrl 站点根(或写到 {@code /api/v3/text-to-speech} 为止)，空串用缺省端点
     * @param apiKey  X-Api-Key
     * @param model   model_id（空串用缺省 {@value #DEFAULT_MODEL}）
     * @param voice   音色 ID，<b>必填</b>——它是路径的一段,没有缺省值
     */
    public DoubaoTts3(String baseUrl, String apiKey, String model, String voice) {
        this.apiKey = apiKey == null ? "" : apiKey.strip();
        this.model = (model == null || model.isBlank()) ? DEFAULT_MODEL : model.strip();
        this.voice = voice == null ? "" : voice.strip();
        this.url = composeUrl(baseUrl, this.voice);
    }

    /** 宽容拼 URL：留空用缺省端点；补默认 scheme；去尾斜杠；音色按路径段转义后接在后面。 */
    static String composeUrl(String base, String voice) {
        String b = VoiceHttp.ensureScheme(base);
        if (b.isEmpty()) b = DEFAULT_BASE;
        while (b.endsWith("/")) b = b.substring(0, b.length() - 1);
        if (!b.endsWith(PREFIX)) b += PREFIX;
        return b + "/" + URLEncoder.encode(voice, StandardCharsets.UTF_8).replace("+", "%20") + SUFFIX;
    }

    /** 构建请求 body（纯函数，可测）。只写我们要定的三样:文本、模型、音频格式;其余用服务端的缺省。 */
    static JsonObject buildBody(String text, String model) {
        JsonObject format = new JsonObject();
        format.addProperty("format", "pcm");
        format.addProperty("sample_rate", SAMPLE_RATE);

        JsonObject body = new JsonObject();
        body.addProperty("text", text);
        body.addProperty("model_id", model);
        body.add("output_format", format);
        return body;
    }

    @Override
    public CompletableFuture<byte[]> synthesize(String text) {
        if (apiKey.isEmpty()) {
            return CompletableFuture.failedFuture(VoiceError.of(VoiceError.NO_KEY, SERVICE));
        }
        if (voice.isEmpty()) {
            return CompletableFuture.failedFuture(VoiceError.of(VoiceError.NO_VOICE, SERVICE));
        }
        HttpRequest request;
        try {
            request = HttpRequest.newBuilder()
                    .uri(VoiceHttp.uriOf(url))
                    .timeout(VoiceHttp.REQUEST_TIMEOUT)
                    .header("Content-Type", "application/json")
                    .header("X-Api-Key", apiKey)
                    .header("X-Request-Id", UUID.randomUUID().toString())
                    .POST(HttpRequest.BodyPublishers.ofString(
                            buildBody(text, model).toString(), StandardCharsets.UTF_8))
                    .build();
        } catch (RuntimeException e) {
            return CompletableFuture.failedFuture(e);
        }
        return VoiceHttp.CLIENT
                .sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .thenApply(resp -> {
                    if (resp.statusCode() / 100 != 2) {
                        throw VoiceHttp.httpError(SERVICE, resp.statusCode(), resp.body());
                    }
                    return WavCodec.encodeMono16(parseEvents(resp.body()), SAMPLE_RATE);
                });
    }

    /**
     * 一行一个事件 → 拼接好的裸 PCM（纯函数，可测）。{@code audio} 是音频分片,
     * 收到 {@code final} 即收工,{@code error} 带着服务端的码与原话抛出去。
     */
    static byte[] parseEvents(String body) {
        byte[] pcm = JsonLineAudio.collect(SERVICE, body, o -> switch (JsonLineAudio.string(o, "event")) {
            case "audio" -> new JsonLineAudio.Step(JsonLineAudio.string(o, "audio"), false);
            case "final" -> new JsonLineAudio.Step("", true);
            case "error" -> throw VoiceError.of(VoiceError.API, SERVICE, errorText(o));
            default -> new JsonLineAudio.Step("", false);
        });
        if (pcm.length == 0) {
            throw VoiceError.of(VoiceError.EMPTY_AUDIO);
        }
        return pcm;
    }

    /** {@code error} 事件里的码与原话,写成 {@code 码: 原话};缺哪样就只写有的那样。 */
    private static String errorText(JsonObject event) {
        if (!event.has("error") || !event.get("error").isJsonObject()) {
            return "";
        }
        JsonObject error = event.getAsJsonObject("error");
        String code = JsonLineAudio.string(error, "code");
        String message = JsonLineAudio.string(error, "message");
        return code.isEmpty() || message.isEmpty() ? code + message : code + ": " + message;
    }

    @Override
    public String describe() {
        return "doubao-3.0(" + url + ", model=" + model + ")";
    }
}
