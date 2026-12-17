package com.dwinovo.numen.api.client.stt;

import com.dwinovo.numen.api.client.voice.VoiceError;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 小米 MiMo ASR 的请求体组装、URL 拼法与回应解析。
 *
 * <p>解析层的纪律与豆包/阶跃一致:读不懂只能往"出错"倒,不能悄悄变成空转写。
 */
class MimoSttTest {

    @Test
    void composeUrlToleratesCommonShapes() {
        assertEquals("https://api.xiaomimimo.com/v1/chat/completions", MimoStt.composeUrl(""));
        assertEquals("https://api.xiaomimimo.com/v1/chat/completions", MimoStt.composeUrl("api.xiaomimimo.com"));
        assertEquals("https://api.xiaomimimo.com/v1/chat/completions", MimoStt.composeUrl("https://api.xiaomimimo.com/v1"));
        assertEquals("https://x.example/v1/chat/completions", MimoStt.composeUrl("https://x.example/v1/chat/completions"));
        assertEquals("http://127.0.0.1:8080/v1/chat/completions", MimoStt.composeUrl("http://127.0.0.1:8080/"));
    }

    @Test
    void bodyPutsWavDataUrlIntoInputAudio() {
        byte[] wav = "RIFFdata".getBytes(StandardCharsets.US_ASCII);
        JsonObject body = MimoStt.buildBody(wav, "mimo-v2.5-asr");
        assertEquals("mimo-v2.5-asr", body.get("model").getAsString());
        JsonObject message = body.getAsJsonArray("messages").get(0).getAsJsonObject();
        assertEquals("user", message.get("role").getAsString());
        JsonObject part = message.getAsJsonArray("content").get(0).getAsJsonObject();
        assertEquals("input_audio", part.get("type").getAsString());
        String data = part.getAsJsonObject("input_audio").get("data").getAsString();
        assertEquals("data:audio/wav;base64," + Base64.getEncoder().encodeToString(wav), data);
        // 不指定语种,交给服务端自动检测
        assertFalse(body.has("asr_options"));
    }

    @Test
    void parsesTranscriptFromFirstChoice() {
        String body = "{\"choices\":[{\"index\":0,\"message\":{\"role\":\"assistant\",\"content\":\"  你好,世界  \"}}]}";
        assertEquals("你好,世界", MimoStt.parseTranscript(body));
    }

    @Test
    void missingChoicesOrContentIsAnError() {
        VoiceError noChoices = assertThrows(VoiceError.class,
                () -> MimoStt.parseTranscript("{\"id\":\"x\"}"));
        assertEquals(VoiceError.REPLY_MISSING, noChoices.code());
        VoiceError nullContent = assertThrows(VoiceError.class,
                () -> MimoStt.parseTranscript("{\"choices\":[{\"message\":{\"content\":null}}]}"));
        assertEquals(VoiceError.REPLY_MISSING, nullContent.code());
    }

    @Test
    void nonJsonResponseFailsLoudly() {
        VoiceError e = assertThrows(VoiceError.class,
                () -> MimoStt.parseTranscript("<html>bad gateway</html>"));
        assertEquals(VoiceError.REPLY_BAD, e.code());
    }

    @Test
    void errorFieldInOkBodyIsAnApiError() {
        VoiceError e = assertThrows(VoiceError.class,
                () -> MimoStt.parseTranscript("{\"error\":{\"message\":\"invalid api key\",\"type\":\"auth\"}}"));
        assertEquals(VoiceError.API, e.code());
        assertTrue(e.getMessage().contains("invalid api key"));
    }

    @Test
    void nonTextContentIsAnError() {
        VoiceError e = assertThrows(VoiceError.class,
                () -> MimoStt.parseTranscript("{\"choices\":[{\"message\":{\"content\":[]}}]}"));
        assertEquals(VoiceError.REPLY_BAD, e.code());
    }
}
