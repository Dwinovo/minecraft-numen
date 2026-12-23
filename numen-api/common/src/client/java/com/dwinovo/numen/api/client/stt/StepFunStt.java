package com.dwinovo.numen.api.client.stt;

import com.dwinovo.numen.api.client.voice.VoiceError;
import com.dwinovo.numen.api.client.voice.VoiceHttp;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Iterator;
import java.util.stream.Stream;

/**
 * 阶跃星辰(StepFun)批量语音识别:{@code POST {base}/v1/audio/asr/sse},私有 JSON 协议
 * (裸 PCM base64 进请求体)+ SSE 返回。边说边出字的是另一个接口({@link StepFunRealtimeStt})。
 *
 * <p>回来的分段在上传之后几十毫秒内就到齐,所以和别的批量后端一样只报定稿({@code transcript.text.done})。
 * 我们的采集格式(16k/16bit/单声道 s16le,{@link SttAudio#FORMAT})与它的 pcm 格式声明逐项一致,零转换。
 */
public final class StepFunStt implements BatchStt {

    private static final String SERVICE = "StepFun ASR";
    public static final String DEFAULT_BASE = "https://api.stepfun.com";

    private final String url;
    private final String apiKey;
    private final String model;

    public StepFunStt(String baseUrl, String apiKey, String model) {
        this.url = VoiceHttp.v1Url(baseUrl, DEFAULT_BASE, "/audio/asr/sse");
        this.apiKey = apiKey == null ? "" : apiKey;
        this.model = model == null ? "" : model;
    }

    @Override
    public String service() {
        return SERVICE;
    }

    @Override
    public HttpRequest.Builder request(byte[] pcm) {
        return HttpRequest.newBuilder()
                .uri(VoiceHttp.uriOf(url))
                .header("Content-Type", "application/json")
                .header("Accept", "text/event-stream")
                .header("Authorization", "Bearer " + apiKey)
                .POST(HttpRequest.BodyPublishers.ofString(buildBody(pcm).toString(), StandardCharsets.UTF_8));
    }

    /** 组装请求体:裸 PCM base64 + 转写与格式声明。language 不发,交给服务端自检
     *  (硬写 zh 会把说英文的主人转坏;缺参错误会原文回给 onError,不静默)。 */
    JsonObject buildBody(byte[] pcm) {
        JsonObject transcription = new JsonObject();
        transcription.addProperty("model", model);
        JsonObject format = new JsonObject();
        format.addProperty("type", "pcm");
        format.addProperty("codec", "pcm_s16le");
        format.addProperty("rate", 16000);
        format.addProperty("bits", 16);
        format.addProperty("channel", 1);
        JsonObject input = new JsonObject();
        input.add("transcription", transcription);
        input.add("format", format);
        JsonObject audio = new JsonObject();
        audio.addProperty("data", Base64.getEncoder().encodeToString(pcm));
        audio.add("input", input);
        JsonObject body = new JsonObject();
        body.add("audio", audio);
        return body;
    }

    /**
     * 每个事件只有一行 {@code data:},事件类型在 JSON 的 {@code type} 里:{@code transcript.text.done} 的 {@code text}
     * 是全文(权威结果),{@code error} 的 {@code message} 是原因,其余(分段到的 {@code transcript.text.delta} 等)不用。
     * 流结束还没见过 done = 协议没走完,报错并附上最后一行帮排查。
     */
    @Override
    public String transcript(Stream<String> lines) {
        String last = "";
        for (Iterator<String> it = lines.iterator(); it.hasNext(); ) {
            String line = it.next();
            if (!line.startsWith("data:")) {
                continue;
            }
            last = line.substring(5).strip();
            JsonObject event;
            try {
                event = JsonParser.parseString(last).getAsJsonObject();
            } catch (RuntimeException e) {
                throw VoiceError.of(e, VoiceError.REPLY_BAD, SERVICE, "event is not JSON: " + last);
            }
            String type = string(event, "type");
            if ("transcript.text.done".equals(type)) {
                String text = string(event, "text");
                if (text == null) {
                    throw VoiceError.of(VoiceError.REPLY_MISSING, SERVICE, "text");
                }
                return text;
            }
            if ("error".equals(type)) {
                String message = string(event, "message");
                throw VoiceError.of(VoiceError.API, SERVICE, message == null ? last : message);
            }
        }
        throw VoiceError.of(VoiceError.REPLY_BAD, SERVICE, "stream ended without transcript.text.done; last: " + last);
    }

    private static String string(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : null;
    }

    @Override
    public String describe() {
        return "stepfun-asr(" + url + ", model=" + model + ")";
    }
}
