package com.dwinovo.numen.api.client.stt;

import com.dwinovo.numen.api.client.voice.MimoChat;
import com.dwinovo.numen.api.client.voice.VoiceError;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.net.http.HttpRequest;
import java.util.Base64;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * 小米 MiMo 语音识别({@code mimo-v2.5-asr}):整段 WAV 的 data URL 放进 user 消息的 {@code input_audio},
 * 转写是回应里 message 的 {@code content}。地址、鉴权与回应的外壳见 {@link MimoChat}。
 *
 * <p>Base64 之后的上限是 10 MB,录音最长 60 秒(见 {@link MicrophoneManager}),装得下。
 */
public final class MimoStt implements BatchStt {

    private static final String SERVICE = "MiMo ASR";

    private final String url;
    private final String apiKey;
    private final String model;

    public MimoStt(String baseUrl, String apiKey, String model) {
        this.url = MimoChat.composeUrl(baseUrl);
        this.apiKey = apiKey == null ? "" : apiKey;
        this.model = model == null ? "" : model;
    }

    @Override
    public String service() {
        return SERVICE;
    }

    @Override
    public HttpRequest.Builder request(byte[] pcm) throws IOException {
        return MimoChat.request(url, apiKey, buildBody(SttAudio.pcmToWav(pcm), model));
    }

    /** 请求体。不发 {@code asr_options.language},交给服务端自动检测(硬写 zh 会把说英文的主人转坏)。 */
    static JsonObject buildBody(byte[] wav, String model) {
        JsonObject inputAudio = new JsonObject();
        inputAudio.addProperty("data", "data:audio/wav;base64," + Base64.getEncoder().encodeToString(wav));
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

    @Override
    public String transcript(Stream<String> lines) {
        JsonElement content = MimoChat.message(SERVICE, lines.collect(Collectors.joining("\n"))).get("content");
        if (content == null || content.isJsonNull()) {
            throw VoiceError.of(VoiceError.REPLY_MISSING, SERVICE, "message.content");
        }
        if (!content.isJsonPrimitive()) {
            throw VoiceError.of(VoiceError.REPLY_BAD, SERVICE, "message.content is not text");
        }
        return content.getAsString().strip();
    }

    @Override
    public String describe() {
        return "mimo-asr(" + url + ", model=" + model + ")";
    }
}
