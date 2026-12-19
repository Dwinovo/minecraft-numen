package com.dwinovo.numen.api.client.voice;

import com.google.gson.JsonObject;

import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;

/**
 * DeepSeek 语音合成：{@code POST {base}/v1/tools/tts}，Bearer 鉴权，
 * JSON body {@code {text, voice_id, format:"wav"}}，响应即裸 WAV 字节(音频边合成边返回),
 * 直接进 {@link WavCodec}。
 *
 * <p>只要 API Key 就能用:地址、音色都有缺省({@value #DEFAULT_BASE}、{@value #DEFAULT_VOICE})。
 * 接口没有模型参数;设置表单里的模型栏用占位 id {@value #DEFAULT_MODEL} 与别家保持同一套栏位,
 * 这个值不会进请求。
 *
 * <p>字段映射:{@code apiKey}={@code Authorization: Bearer}(DeepSeek 开放平台的 API Key)、
 * {@code voice}={@code voice_id}(空则 {@value #DEFAULT_VOICE},另一个可选值是 {@code tide})。
 * 没有模型参数;语种由服务端按文本自动识别。
 *
 * <p><b>提前结束的响应按失败处理</b>:文档说明音频已经开始返回后若合成失败,响应会中途断开,
 * 所以 {@code Content-Length} 与实收字节对不上(或读流途中连接断掉)都不交付音频。
 *
 * <p>端点文档:<a href="https://api-docs.deepseek.com/zh-cn/guides/tts">DeepSeek TTS API</a>
 */
public final class DeepSeekTts implements TtsBackend {

    /** 界面上说的服务名(商标,不翻译)。 */
    private static final String SERVICE = "DeepSeek";

    private static final String PATH = "/v1/tools/tts";

    /** 缺省端点——DeepSeek 开放平台。 */
    public static final String DEFAULT_BASE = "https://api.deepseek.com";

    /** 缺省音色(海星,女声);另一个可选值是 {@code tide}(暗潮,男声)。 */
    public static final String DEFAULT_VOICE = "stella";

    /** 设置表单模型栏的占位 id;DeepSeek TTS 接口没有模型参数,不会发给服务端。 */
    public static final String DEFAULT_MODEL = "deepseek-tts";

    private final String url;
    private final String apiKey;
    private final String voice;

    /**
     * @param baseUrl 站点根(或写到 {@code /v1} 为止),空串用缺省端点
     * @param apiKey  DeepSeek API Key
     * @param voice   音色 id(空串用缺省 {@value #DEFAULT_VOICE})
     */
    public DeepSeekTts(String baseUrl, String apiKey, String voice) {
        this.url = composeUrl(baseUrl);
        this.apiKey = apiKey == null ? "" : apiKey.strip();
        this.voice = voiceOf(voice);
    }

    /** 条目里写的音色实际用的是哪个:空着是 {@value #DEFAULT_VOICE}。 */
    public static String voiceOf(String written) {
        return (written == null || written.isBlank()) ? DEFAULT_VOICE : written.strip();
    }

    /** 宽容拼 URL:留空用缺省端点;补默认 scheme;去尾斜杠;已带完整路径直接用;带 /v1 只补后半;否则补 /v1/tools/tts。 */
    static String composeUrl(String base) {
        String b = VoiceHttp.ensureScheme(base);
        if (b.isEmpty()) b = DEFAULT_BASE;
        while (b.endsWith("/")) b = b.substring(0, b.length() - 1);
        if (b.endsWith(PATH)) return b;
        if (b.endsWith("/v1")) return b + "/tools/tts";
        return b + PATH;
    }

    /** 构建请求 body(纯函数,可测):文本、音色、wav;没有模型字段。 */
    static JsonObject buildBody(String text, String voice) {
        JsonObject body = new JsonObject();
        body.addProperty("text", text);
        body.addProperty("voice_id", voiceOf(voice));
        body.addProperty("format", "wav");
        return body;
    }

    @Override
    public CompletableFuture<byte[]> synthesize(String text) {
        if (apiKey.isEmpty()) {
            return CompletableFuture.failedFuture(VoiceError.of(VoiceError.NO_KEY, SERVICE));
        }
        HttpRequest request;
        try {
            request = HttpRequest.newBuilder()
                    .uri(VoiceHttp.uriOf(url))
                    .timeout(VoiceHttp.REQUEST_TIMEOUT)
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + apiKey)
                    .POST(HttpRequest.BodyPublishers.ofString(
                            buildBody(text, voice).toString(), StandardCharsets.UTF_8))
                    .build();
        } catch (RuntimeException e) {
            // 坏配置(空/坏 URL 等)只能走异步失败通道——同步抛会把调用线程(渲染线程/管线)带走。
            return CompletableFuture.failedFuture(e);
        }
        return VoiceHttp.CLIENT.sendAsync(request, HttpResponse.BodyHandlers.ofByteArray())
                .thenApply(resp -> {
                    if (resp.statusCode() / 100 != 2) {
                        throw VoiceHttp.httpError(SERVICE, resp.statusCode(),
                                new String(resp.body(), StandardCharsets.UTF_8));
                    }
                    return audioOf(resp.body(),
                            resp.headers().firstValueAsLong("Content-Length").orElse(-1L));
                });
    }

    /**
     * 200 的响应体 → WAV 字节(纯函数,可测)。空体是没有音频;声明了长度却对不上是响应中途断了
     * ——DeepSeek 文档要求把提前结束的响应当失败,不能把半段 WAV 交给解码器。
     */
    static byte[] audioOf(byte[] body, long contentLength) {
        if (body == null || body.length == 0) {
            throw VoiceError.of(VoiceError.EMPTY_AUDIO);
        }
        if (contentLength >= 0 && body.length != contentLength) {
            throw VoiceError.of(VoiceError.REPLY_BAD, SERVICE,
                    "audio truncated (" + body.length + "/" + contentLength + " bytes)");
        }
        return body;
    }

    @Override
    public String describe() {
        return "deepseek(" + url + ", voice=" + voice + ")";
    }
}
