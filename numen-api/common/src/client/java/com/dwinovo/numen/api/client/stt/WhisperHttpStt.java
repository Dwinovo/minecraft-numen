package com.dwinovo.numen.api.client.stt;

import com.dwinovo.numen.api.client.voice.VoiceError;
import com.dwinovo.numen.api.client.voice.VoiceHttp;
import com.google.gson.JsonElement;

import java.io.IOException;
import java.net.http.HttpRequest;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * OpenAI 兼容的批量语音转写:{@code POST {base}/v1/audio/transcriptions},
 * multipart/form-data 上传整段 WAV(字段 {@code file} + {@code model}),Bearer 鉴权,
 * 响应 {@code {"text":"..."}}。OpenAI 官方、硅基流动、Groq 等一票服务都是这套。
 */
public final class WhisperHttpStt implements BatchStt {

    /** 这套协议背后可以是任何一家,报错里只说是语音识别。 */
    private static final String SERVICE = "STT";
    /** 缺省端点(硅基流动,国内直连、有免费/廉价 whisper 兼容模型)。接别家改 URL 即可。 */
    public static final String DEFAULT_BASE = "https://api.siliconflow.cn";

    private final String url;
    private final String apiKey;
    private final String model;

    public WhisperHttpStt(String baseUrl, String apiKey, String model) {
        this.url = VoiceHttp.v1Url(baseUrl, DEFAULT_BASE, "/audio/transcriptions");
        this.apiKey = apiKey == null ? "" : apiKey;
        this.model = model == null ? "" : model;
    }

    @Override
    public String service() {
        return SERVICE;
    }

    @Override
    public HttpRequest.Builder request(byte[] pcm) throws IOException {
        String boundary = "----numen" + Long.toHexString(System.nanoTime());
        HttpRequest.Builder request = HttpRequest.newBuilder()
                .uri(VoiceHttp.uriOf(url))
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(
                        Multipart.build(boundary, model, "audio.wav", SttAudio.pcmToWav(pcm))));
        if (!apiKey.isBlank()) {   // 自建端点常无鉴权:空钥不带 Authorization
            request.header("Authorization", "Bearer " + apiKey);
        }
        return request;
    }

    @Override
    public String transcript(Stream<String> lines) {
        JsonElement text = VoiceHttp.json(SERVICE, lines.collect(Collectors.joining("\n"))).get("text");
        if (text == null || !text.isJsonPrimitive()) {
            throw VoiceError.of(VoiceError.REPLY_MISSING, SERVICE, "text");
        }
        return text.getAsString().strip();
    }

    @Override
    public String describe() {
        return "whisper-http(" + url + ", model=" + model + ")";
    }
}
