package com.dwinovo.numen.api.client.voice;

import com.google.gson.JsonObject;

import java.net.http.HttpRequest;

/**
 * OpenAI 兼容语音合成：{@code POST {base}/v1/audio/speech}，
 * body {@code {"model","voice","input","response_format":"wav"}}，Bearer 鉴权。
 * OpenAI 官方、硅基流动（CosyVoice 系列）等一批服务都是这套协议。
 *
 * <p>URL 组装与 LLM 侧同一套宽容规则：填站点根（https://api.siliconflow.cn）、
 * 填到 /v1、或直接填完整 /v1/audio/speech 都行。
 */
public final class OpenAiCompatibleTts implements HttpTts {

    private static final String SPEECH_SUFFIX = "/audio/speech";

    private final String url;
    private final String apiKey;
    private final String model;
    private final String voice;

    public OpenAiCompatibleTts(String baseUrl, String apiKey, String model, String voice) {
        this.url = composeUrl(baseUrl);
        this.apiKey = apiKey == null ? "" : apiKey;
        this.model = model == null ? "" : model;
        this.voice = voice == null ? "" : voice;
    }

    /** 缺省端点(硅基流动,国内直连、有免费 TTS 模型)——"OpenAI 兼容"没有唯一官方,
     *  这里选一个开箱能用的;接别家(OpenAI 本尊等)手动改 URL 即可。 */
    public static final String DEFAULT_BASE = "https://api.siliconflow.cn";

    static String composeUrl(String base) {
        return VoiceHttp.v1Url(base, DEFAULT_BASE, SPEECH_SUFFIX);
    }

    @Override
    public String service() {
        return "TTS";
    }

    @Override
    public HttpRequest.Builder request(String text) {
        JsonObject body = new JsonObject();
        body.addProperty("model", model);
        body.addProperty("input", text);
        body.addProperty("voice", voice);
        body.addProperty("response_format", "wav");
        HttpRequest.Builder request = VoiceHttp.postJson(url, body);
        if (!apiKey.isBlank()) {   // 自建端点常无鉴权:空钥不带 Authorization
            request.header("Authorization", "Bearer " + apiKey);
        }
        return request;
    }

    @Override
    public String describe() {
        return "openai-compatible(" + url + ", model=" + model + ", voice=" + voice + ")";
    }
}
