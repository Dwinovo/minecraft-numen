package com.dwinovo.numen.api.client.voice;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.util.Base64;
import java.util.concurrent.ExecutionException;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 豆包语音合成 3.0:音色进路径、请求体形状、事件流拼接与错误事件。 */
class DoubaoTts3Test {

    private static final String VOICE = "multi_female_x_v3_bigtts";
    private static final String PATH = "/api/v3/text-to-speech/" + VOICE + "/streaming";

    // ---- composeUrl ----

    @Test
    void blankUrlFallsBackToOfficialEndpoint() {
        assertEquals(DoubaoTts3.DEFAULT_BASE + PATH, DoubaoTts3.composeUrl("", VOICE));
        assertEquals(DoubaoTts3.DEFAULT_BASE + PATH, DoubaoTts3.composeUrl(null, VOICE));
    }

    @Test
    void theVoiceGoesIntoThePathAfterTheSiteRootOrTheApiPrefix() {
        assertEquals("https://example.com" + PATH, DoubaoTts3.composeUrl("example.com///", VOICE));
        assertEquals("https://example.com" + PATH,
                DoubaoTts3.composeUrl("https://example.com/api/v3/text-to-speech/", VOICE));
    }

    @Test
    void aVoiceIdIsEscapedAsOnePathSegment() {
        assertEquals(DoubaoTts3.DEFAULT_BASE + "/api/v3/text-to-speech/a%2Fb%20c/streaming",
                DoubaoTts3.composeUrl("", "a/b c"));
    }

    // ---- buildBody ----

    @Test
    void bodyAsksForPcmSoWavCodecCanTakeItDirectly() {
        JsonObject body = DoubaoTts3.buildBody("你好", DoubaoTts3.DEFAULT_MODEL);
        assertEquals("你好", body.get("text").getAsString());
        assertEquals("doubao-seed-tts-3.0", body.get("model_id").getAsString());
        JsonObject format = body.getAsJsonObject("output_format");
        // mp3 是服务端默认值,我们必须显式要 pcm——JDK 没有 mp3 解码器
        assertEquals("pcm", format.get("format").getAsString());
        assertEquals(DoubaoTts3.SAMPLE_RATE, format.get("sample_rate").getAsInt());
    }

    // ---- parseEvents ----

    @Test
    void joinsAudioEventsInOrderAndSkipsTheOthers() {
        String body = "{\"event\":\"ready\",\"session_id\":\"s\"}\n"
                + audio(new byte[]{1, 2}) + "\n"
                + "{\"event\":\"alignment\",\"alignment\":{}}\n\n"
                + audio(new byte[]{3, 4}) + "\n"
                + "{\"event\":\"final\",\"is_final\":true}\n";
        assertArrayEquals(new byte[]{1, 2, 3, 4}, DoubaoTts3.parseEvents(body));
    }

    @Test
    void stopsAtTheFinalEvent() {
        assertArrayEquals(new byte[]{9},
                DoubaoTts3.parseEvents(audio(new byte[]{9}) + "\n{\"event\":\"final\"}\nnot json at all"));
    }

    @Test
    void anErrorEventCarriesItsCodeAndMessage() {
        var e = assertThrows(IllegalStateException.class, () -> DoubaoTts3.parseEvents(audio(new byte[]{1}) + "\n"
                + "{\"event\":\"error\",\"error\":{\"type\":\"authorization_error\",\"code\":\"voice_access_denied\","
                + "\"message\":\"voice not granted\"}}"));
        assertTrue(e.getMessage().contains("voice_access_denied"), e.getMessage());
        assertTrue(e.getMessage().contains("voice not granted"), e.getMessage());
    }

    @Test
    void aReplyWithoutAudioIsAnError() {
        assertThrows(IllegalStateException.class, () -> DoubaoTts3.parseEvents(""));
        assertThrows(IllegalStateException.class,
                () -> DoubaoTts3.parseEvents("{\"event\":\"ready\"}\n{\"event\":\"final\"}"));
    }

    @Test
    void invalidBase64IsRejected() {
        assertThrows(IllegalStateException.class,
                () -> DoubaoTts3.parseEvents("{\"event\":\"audio\",\"audio\":\"!!!not base64!!!\"}"));
    }

    // ---- 必填项 ----

    @Test
    void missingKeyOrVoiceFailsWithoutTouchingTheNetwork() {
        var noKey = new DoubaoTts3("", "", "", VOICE).synthesize("嗨");
        assertTrue(noKey.isCompletedExceptionally());
        assertThrows(ExecutionException.class, noKey::get);

        var noVoice = new DoubaoTts3("", "key", "", "  ").synthesize("嗨");
        assertTrue(noVoice.isCompletedExceptionally());
        assertThrows(ExecutionException.class, noVoice::get);
    }

    @Test
    void describeNamesTheModelAndNeverLeaksTheKey() {
        String d = new DoubaoTts3("", "super-secret-key", "  ", VOICE).describe();
        assertTrue(d.contains(DoubaoTts3.DEFAULT_MODEL), d);
        assertTrue(d.contains(VOICE), d);
        assertFalse(d.contains("super-secret-key"), d);
    }

    private static String audio(byte[] bytes) {
        return "{\"event\":\"audio\",\"audio\":\"" + Base64.getEncoder().encodeToString(bytes) + "\"}";
    }
}
