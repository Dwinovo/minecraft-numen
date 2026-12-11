package com.dwinovo.numen.api.client.voice;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.ByteArrayOutputStream;
import java.util.Base64;
import java.util.function.Function;

/**
 * 一行一个 JSON 对象的合成回应 → 拼接好的裸音频。分行、逐行解析、按序拼 base64 分片是这里的事;
 * 一行里哪个字段是音频、哪一行算收尾、哪一行是出错,各家协议不同,由调用方的 {@code read} 说。
 */
final class JsonLineAudio {

    /**
     * 一行读出了什么。
     *
     * @param audio 这一行带的 base64 音频;没带是空串
     * @param last  读到这一行就收工,后面的不再看
     */
    record Step(String audio, boolean last) {}

    private JsonLineAudio() {}

    /**
     * @param service 出错时报的服务名
     * @param read    一行 → 读出了什么;这一行是服务端报错就由它抛
     * @return 拼好的音频;一片都没有是空数组,算不算错由调用方定(它知道服务端有没有留话)
     */
    static byte[] collect(String service, String body, Function<JsonObject, Step> read) {
        ByteArrayOutputStream audio = new ByteArrayOutputStream();
        int lines = 0;
        for (String raw : (body == null ? "" : body).split("\\R")) {
            String line = raw.strip();
            if (line.isEmpty()) continue;
            lines++;
            JsonObject o;
            try {
                o = JsonParser.parseString(line).getAsJsonObject();
            } catch (RuntimeException e) {
                throw VoiceError.of(e, VoiceError.REPLY_BAD, service, "not JSON");
            }
            Step step = read.apply(o);
            if (!step.audio().isBlank()) {
                try {
                    audio.writeBytes(Base64.getDecoder().decode(step.audio()));
                } catch (IllegalArgumentException e) {
                    throw VoiceError.of(e, VoiceError.REPLY_BAD, service, "invalid base64 audio");
                }
            }
            if (step.last()) break;
        }
        if (lines == 0) {
            throw VoiceError.of(VoiceError.REPLY_BAD, service, "empty reply");
        }
        return audio.toByteArray();
    }

    /** 对象里的一个字符串字段;没有或不是基本值是空串。 */
    static String string(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : "";
    }
}
