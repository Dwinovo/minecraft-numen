package com.dwinovo.numen.api.client.stt;

import com.dwinovo.numen.api.client.voice.VoiceError;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 阶跃实时 WebSocket 识别的指令形状与事件解析。
 *
 * <p>2.5 模型的 delta.text 是累计全文,要整体替换;1.1 旧模型是增量片段,要按序拼接。
 * completed 的 transcript 是权威结果,缺字段必须报错而不是悄悄变成空转写。
 */
class StepFunRealtimeSttTest {

    private static JsonObject json(String s) {
        return JsonParser.parseString(s).getAsJsonObject();
    }

    private static final class Rec implements StepFunRealtimeStt.Transcript.Sink {
        final List<String> partials = new ArrayList<>();
        String done;
        VoiceError error;

        @Override public void partial(String text) { partials.add(text); }

        @Override public void done(String text) { done = text; }

        @Override public void error(VoiceError e) { error = e; }
    }

    // ---- 发出去的指令 ----

    @Test
    void sessionUpdateDescribesTheCaptureFormatAndModel() {
        JsonObject root = json(StepFunRealtimeStt.sessionUpdate("event_1", "stepaudio-2.5-asr-stream"));
        assertEquals("event_1", root.get("event_id").getAsString());
        assertEquals("session.update", root.get("type").getAsString());

        JsonObject input = root.getAsJsonObject("session")
                .getAsJsonObject("audio").getAsJsonObject("input");
        JsonObject format = input.getAsJsonObject("format");
        assertEquals("pcm", format.get("type").getAsString());
        assertEquals("pcm_s16le", format.get("codec").getAsString());
        assertEquals((int) SttAudio.FORMAT.getSampleRate(), format.get("rate").getAsInt());
        assertEquals(SttAudio.FORMAT.getSampleSizeInBits(), format.get("bits").getAsInt());
        assertEquals(SttAudio.FORMAT.getChannels(), format.get("channel").getAsInt());

        JsonObject transcription = input.getAsJsonObject("transcription");
        assertEquals("stepaudio-2.5-asr-stream", transcription.get("model").getAsString());
        assertTrue(transcription.get("enable_itn").getAsBoolean());
        assertFalse(transcription.has("language"), "language 交给服务端自检");
        assertFalse(input.has("turn_detection"), "不开 server_vad,收尾由 client commit 触发");
    }

    @Test
    void appendCarriesTheChunkAsBase64Pcm() {
        byte[] pcm = new byte[]{1, 2, 3, 4};
        JsonObject root = json(StepFunRealtimeStt.appendAudio("event_2", pcm));
        assertEquals("event_2", root.get("event_id").getAsString());
        assertEquals("input_audio_buffer.append", root.get("type").getAsString());
        assertEquals("AQIDBA==", root.get("audio").getAsString());
        assertEquals(java.util.Arrays.toString(pcm),
                java.util.Arrays.toString(Base64.getDecoder().decode(root.get("audio").getAsString())));
    }

    @Test
    void commitCarriesAnEventId() {
        JsonObject root = json(StepFunRealtimeStt.commit("event_3"));
        assertEquals("event_3", root.get("event_id").getAsString());
        assertEquals("input_audio_buffer.commit", root.get("type").getAsString());
    }

    // ---- 事件解析 ----

    @Test
    void twoPointFiveDeltaIsCumulativeText() {
        var ev = StepFunRealtimeStt.readEvent("""
                {"type":"conversation.item.input_audio_transcription.delta",
                 "meta":{"session_id":"sse_1","timestamp":1},
                 "item_id":"item_1","content_index":0,
                 "text":"你好请问有什么可以帮助您的","stash":"退款"}""");
        assertEquals("conversation.item.input_audio_transcription.delta", ev.type());
        assertEquals("你好请问有什么可以帮助您的", ev.text());
        assertNull(ev.error());
    }

    @Test
    void onePointOneDeltaIsIncrementalText() {
        var ev = StepFunRealtimeStt.readEvent("""
                {"type":"conversation.item.input_audio_transcription.delta",
                 "text":"你好","start_time":0,"end_time":500}""");
        assertEquals("你好", ev.text());
    }

    @Test
    void completedCarriesTheAuthoritativeTranscript() {
        var ev = StepFunRealtimeStt.readEvent("""
                {"type":"conversation.item.input_audio_transcription.completed",
                 "item_id":"item_1","content_index":0,"transcript":"你好，世界",
                 "usage":{"prompt_tokens":0,"completion_tokens":10,"total_tokens":10}}""");
        assertEquals("conversation.item.input_audio_transcription.completed", ev.type());
        assertEquals("你好，世界", ev.transcript());
        assertNull(ev.error());
    }

    @Test
    void errorCarriesCodeAndMessage() {
        var ev = StepFunRealtimeStt.readEvent("""
                {"type":"error",
                 "error":{"type":"invalid_request_error","code":"invalid_value",
                          "message":"bad audio format","param":"audio","event_id":"event_9"}}""");
        assertNotNull(ev.error());
        assertTrue(ev.error().contains("invalid_value"), ev.error());
        assertTrue(ev.error().contains("bad audio format"), ev.error());
    }

    @Test
    void lifecycleAndUnknownEventsAreIgnored() {
        for (String s : new String[]{
                "{\"type\":\"session.created\",\"session\":{}}",
                "{\"type\":\"session.updated\",\"session\":{}}",
                "{\"type\":\"input_audio_buffer.committed\",\"item_id\":\"item_1\"}",
                "{\"type\":\"conversation.item.created\",\"item\":{}}",
                "{\"type\":\"meta.heartbeat\",\"ok\":true}"}) {
            var ev = StepFunRealtimeStt.readEvent(s);
            assertNull(ev.error(), s);
            assertNull(ev.text(), s);
            assertNull(ev.transcript(), s);
        }
    }

    @Test
    void unreadablePayloadsAreIgnoredRatherThanTreatedAsFailures() {
        for (String bad : new String[]{"", "not json", "{}", "[]"}) {
            var ev = StepFunRealtimeStt.readEvent(bad);
            assertEquals("", ev.type(), bad);
            assertNull(ev.error(), bad);
        }
    }

    // ---- 回调语义 ----

    @Test
    void cumulativeDeltasReplaceTheDisplayedText() {
        Rec rec = new Rec();
        StepFunRealtimeStt.Transcript t = new StepFunRealtimeStt.Transcript(
                StepFunRealtimeStt.DEFAULT_MODEL, rec);
        t.accept("{\"type\":\"conversation.item.input_audio_transcription.delta\",\"text\":\"识别的\"}");
        t.accept("{\"type\":\"conversation.item.input_audio_transcription.delta\",\"text\":\"识别的文字\"}");
        assertEquals(List.of("识别的", "识别的文字"), rec.partials);
        assertEquals("识别的文字", t.text());
        assertNull(rec.done);
        assertNull(rec.error);
    }

    @Test
    void incrementalDeltasAreAppendedForTheOldModel() {
        Rec rec = new Rec();
        StepFunRealtimeStt.Transcript t = new StepFunRealtimeStt.Transcript(
                StepFunRealtimeStt.INCREMENTAL_MODEL, rec);
        t.accept("{\"type\":\"conversation.item.input_audio_transcription.delta\",\"text\":\"识别\"}");
        t.accept("{\"type\":\"conversation.item.input_audio_transcription.delta\",\"text\":\"的文字\"}");
        assertEquals(List.of("识别", "识别的文字"), rec.partials);
        assertEquals("识别的文字", t.text());
        assertNull(rec.error);
    }

    @Test
    void completedWinsAndBecomesFinal() {
        Rec rec = new Rec();
        StepFunRealtimeStt.Transcript t = new StepFunRealtimeStt.Transcript(
                StepFunRealtimeStt.DEFAULT_MODEL, rec);
        t.accept("{\"type\":\"conversation.item.input_audio_transcription.delta\",\"text\":\"你好\"}");
        t.accept("{\"type\":\"conversation.item.input_audio_transcription.completed\",\"transcript\":\"你好，世界\"}");
        assertEquals("你好，世界", rec.done);
        assertNull(rec.error);
    }

    @Test
    void completedWithoutTranscriptIsAnErrorNotEmptyTranscript() {
        Rec rec = new Rec();
        StepFunRealtimeStt.Transcript t = new StepFunRealtimeStt.Transcript(
                StepFunRealtimeStt.DEFAULT_MODEL, rec);
        t.accept("{\"type\":\"conversation.item.input_audio_transcription.completed\",\"usage\":{}}");
        assertNull(rec.done);
        assertNotNull(rec.error);
        assertEquals(VoiceError.REPLY_MISSING, rec.error.code());
    }

    @Test
    void errorEventBecomesApiError() {
        Rec rec = new Rec();
        StepFunRealtimeStt.Transcript t = new StepFunRealtimeStt.Transcript(
                StepFunRealtimeStt.DEFAULT_MODEL, rec);
        t.accept("{\"type\":\"error\",\"error\":{\"code\":\"max_idle_timeout\",\"message\":\"idle\"}}");
        assertNotNull(rec.error);
        assertEquals(VoiceError.API, rec.error.code());
        assertTrue(rec.error.getMessage().contains("max_idle_timeout"), rec.error.getMessage());
    }

    @Test
    void emptyDeltaDoesNotWipeWhatWeHave() {
        Rec rec = new Rec();
        StepFunRealtimeStt.Transcript t = new StepFunRealtimeStt.Transcript(
                StepFunRealtimeStt.DEFAULT_MODEL, rec);
        t.accept("{\"type\":\"conversation.item.input_audio_transcription.delta\",\"text\":\"有\"}");
        t.accept("{\"type\":\"conversation.item.input_audio_transcription.delta\",\"text\":\"\"}");
        assertEquals(List.of("有"), rec.partials);
        assertEquals("有", t.text());
    }

    // ---- 配置 ----

    @Test
    void blanksFallBackToTheDocumentedEndpointAndModel() {
        String described = new StepFunRealtimeStt("", "k", "").describe();
        assertTrue(described.contains(StepFunRealtimeStt.DEFAULT_URL), described);
        assertTrue(described.contains(StepFunRealtimeStt.DEFAULT_MODEL), described);
        assertTrue(new StepFunRealtimeStt(null, null, null).describe().contains(StepFunRealtimeStt.DEFAULT_MODEL));
    }

    @Test
    void describeNeverLeaksTheKey() {
        assertFalse(new StepFunRealtimeStt("", "sk-supersecret", "").describe().contains("supersecret"));
    }
}
