package com.dwinovo.numen.api.client.voice;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;

/**
 * 小米 MiMo 的语音接口:合成({@link MimoTts})与识别({@code MimoStt})都走 {@code POST {base}/v1/chat/completions}
 * 这一个地址,鉴权一样,回应的外壳也一样({@code choices[0].message});各自只写自己的请求体和从 message 里取什么。
 *
 * <p>端点文档:<a href="https://mimo.mi.com/docs/zh-CN/api/audio/tts">合成</a>、
 * <a href="https://mimo.mi.com/docs/zh-CN/api/audio/Speech-Recognition-post.md">识别</a>
 */
public final class MimoChat {

    /** 缺省端点——小米 MiMo 官方 API。 */
    public static final String DEFAULT_BASE = "https://api.xiaomimimo.com";

    private MimoChat() {}

    public static String composeUrl(String base) {
        return VoiceHttp.v1Url(base, DEFAULT_BASE, "/chat/completions");
    }

    /** 官方两种鉴权({@code api-key} 与 Bearer)二选一,取文档首选的 {@code api-key}。 */
    public static HttpRequest.Builder request(String url, String apiKey, JsonObject body) {
        return HttpRequest.newBuilder()
                .uri(VoiceHttp.uriOf(url))
                .header("Content-Type", "application/json")
                .header("api-key", apiKey)
                .POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8));
    }

    /** 从回应里取出 {@code choices[0].message};没有就报缺哪个字段。 */
    public static JsonObject message(String service, String reply) {
        JsonElement choices = VoiceHttp.json(service, reply).get("choices");
        if (choices == null || !choices.isJsonArray()) {
            throw VoiceError.of(VoiceError.REPLY_MISSING, service, "choices");
        }
        JsonArray list = choices.getAsJsonArray();
        if (list.isEmpty()) {
            throw VoiceError.of(VoiceError.REPLY_BAD, service, "choices is empty");
        }
        JsonElement message = list.get(0).isJsonObject() ? list.get(0).getAsJsonObject().get("message") : null;
        if (message == null || !message.isJsonObject()) {
            throw VoiceError.of(VoiceError.REPLY_MISSING, service, "message");
        }
        return message.getAsJsonObject();
    }
}
