package com.dwinovo.numen.api.client.stt;

import com.dwinovo.numen.api.client.voice.VoiceError;
import com.dwinovo.numen.api.client.voice.VoiceHttp;
import com.google.gson.JsonElement;

import java.io.IOException;
import java.net.http.HttpRequest;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * 把整段 WAV 当文件上传的识别服务:multipart/form-data(字段 {@code file},要选模型的再加 {@code model}),Bearer 鉴权,
 * 响应 {@code {"text":"..."}}。发到哪个地址、叫什么名字由 {@link SttBackends} 那一条说。
 */
public final class FileUploadStt implements BatchStt {

    private final String service;
    private final String url;
    private final String apiKey;
    private final String model;

    /**
     * @param url   完整的请求地址
     * @param model 空串是不发这个字段
     */
    FileUploadStt(String service, String url, String apiKey, String model) {
        this.service = service;
        this.url = url;
        this.apiKey = apiKey == null ? "" : apiKey;
        this.model = model == null ? "" : model.strip();
    }

    @Override
    public String service() {
        return service;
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
        JsonElement text = VoiceHttp.json(service, lines.collect(Collectors.joining("\n"))).get("text");
        if (text == null || !text.isJsonPrimitive()) {
            throw VoiceError.of(VoiceError.REPLY_MISSING, service, "text");
        }
        return text.getAsString().strip();
    }

    @Override
    public String describe() {
        return service + "(" + url + (model.isEmpty() ? "" : ", model=" + model) + ")";
    }
}
