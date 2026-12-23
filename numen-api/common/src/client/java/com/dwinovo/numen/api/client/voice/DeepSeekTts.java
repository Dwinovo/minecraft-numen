package com.dwinovo.numen.api.client.voice;

import com.google.gson.JsonObject;

import java.net.http.HttpRequest;

/**
 * DeepSeek 语音合成:{@code POST {base}/v1/tools/tts},Bearer 鉴权,JSON body {@code {text, voice_id, format}}。
 * 没有模型参数,语种由服务端按文本自己认。
 *
 * <p>音频取 {@code pcm}(文档写明 24kHz、16 位、单声道):回应是边合成边发的,发 WAV 头的那一刻总长还没定;
 * 裸 PCM 收齐了再由 {@link WavCodec#encodeMono16} 补头,长度就是实际的。合成到一半失败时对方直接断开,
 * 那是一次网络错误,半句音频到不了这里。
 *
 * <p>端点文档:<a href="https://api-docs.deepseek.com/zh-cn/guides/tts">DeepSeek TTS API</a>
 */
public final class DeepSeekTts implements HttpTts {

    private static final String SERVICE = "DeepSeek";

    /** 缺省端点——DeepSeek 开放平台。 */
    public static final String DEFAULT_BASE = "https://api.deepseek.com";

    /** 缺省音色(女声);另一个可选值是 {@code tide}(男声)。 */
    public static final String DEFAULT_VOICE = "stella";

    /** {@code format:"pcm"} 的采样率,由服务端定。 */
    static final int SAMPLE_RATE = 24_000;

    private final String url;
    private final String apiKey;
    private final String voice;

    /**
     * @param baseUrl 站点根、写到 {@code /v1} 或完整地址,空串用缺省端点
     * @param apiKey  DeepSeek API Key
     * @param voice   音色 id(空串用缺省 {@value #DEFAULT_VOICE})
     */
    public DeepSeekTts(String baseUrl, String apiKey, String voice) {
        this.url = VoiceHttp.v1Url(baseUrl, DEFAULT_BASE, "/tools/tts");
        this.apiKey = apiKey == null ? "" : apiKey.strip();
        this.voice = voiceOf(voice);
    }

    /** 条目里写的音色实际用的是哪个:空着是 {@value #DEFAULT_VOICE}。 */
    public static String voiceOf(String written) {
        return (written == null || written.isBlank()) ? DEFAULT_VOICE : written.strip();
    }

    @Override
    public String service() {
        return SERVICE;
    }

    @Override
    public HttpRequest.Builder request(String text) {
        if (apiKey.isEmpty()) {
            throw VoiceError.of(VoiceError.NO_KEY, SERVICE);
        }
        JsonObject body = new JsonObject();
        body.addProperty("text", text);
        body.addProperty("voice_id", voice);
        body.addProperty("format", "pcm");
        return VoiceHttp.postJson(url, body).header("Authorization", "Bearer " + apiKey);
    }

    @Override
    public byte[] wav(byte[] reply) {
        return WavCodec.encodeMono16(reply, SAMPLE_RATE);
    }

    @Override
    public String describe() {
        return "deepseek(" + url + ", voice=" + voice + ")";
    }
}
