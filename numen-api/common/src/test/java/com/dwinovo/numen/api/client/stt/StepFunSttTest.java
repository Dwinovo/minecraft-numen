package com.dwinovo.numen.api.client.stt;

import com.dwinovo.numen.api.client.voice.VoiceError;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 阶跃 ASR 的 SSE 解析与 URL 组装。
 *
 * <p>解析层的要紧处与豆包同一条纪律:读不懂只能往"出错"倒——done 缺文本字段、
 * 流结束没有 done、data 不是 JSON,都必须是明确的错误,不能悄悄变成空转写。
 */
class StepFunSttTest {

    private static final class Rec implements StepFunStt.SseTranscript.Sink {
        String done;
        VoiceError error;

        @Override public void done(String text) { done = text; }

        @Override public void error(VoiceError e) { error = e; }
    }

    private static void feed(StepFunStt.SseTranscript t, String... lines) {
        for (String l : lines) t.acceptLine(l);
    }

    /** 线上实际回来的样子(12-16 实测):只有 data 行,类型在 JSON 的 type 里。 */
    @Test
    void theWireShapeYieldsTheDoneText() {
        Rec rec = new Rec();
        StepFunStt.SseTranscript t = new StepFunStt.SseTranscript(rec);
        feed(t,
                "data: {\"type\":\"transcript.text.delta\",\"meta\":{\"session_id\":\"s\",\"timestamp\":1},\"delta\":\"帮我去砍 \",\"start_time\":0,\"end_time\":0}", "",
                "data: {\"type\":\"transcript.text.delta\",\"meta\":{\"session_id\":\"s\",\"timestamp\":2},\"delta\":\"10 个橡木。\",\"start_time\":0,\"end_time\":0}", "",
                "data: {\"type\":\"transcript.text.done\",\"meta\":{\"session_id\":\"s\",\"timestamp\":3},\"text\":\"帮我去砍 10 个橡木。\",\"usage\":{\"type\":\"tokens\",\"total_tokens\":135}}", "");
        t.end();
        assertEquals("帮我去砍 10 个橡木。", rec.done);
        assertNull(rec.error);
    }

    @Test
    void errorEventReportsItsMessage() {
        Rec rec = new Rec();
        StepFunStt.SseTranscript t = new StepFunStt.SseTranscript(rec);
        feed(t, "data: {\"type\":\"error\",\"meta\":{\"session_id\":\"s\",\"timestamp\":1},\"message\":\"quota exceeded\"}", "");
        t.end();
        assertTrue(rec.error != null && VoiceError.API.equals(rec.error.code()));
        assertTrue(rec.error.getMessage().contains("quota exceeded"));
    }

    @Test
    void streamEndingWithoutDoneIsAnError() {
        Rec rec = new Rec();
        StepFunStt.SseTranscript t = new StepFunStt.SseTranscript(rec);
        feed(t, "data: {\"type\":\"transcript.text.delta\",\"delta\":\"半截\"}", "");
        t.end();
        assertNull(rec.done);
        assertTrue(rec.error != null && rec.error.getMessage().contains("done"));
    }

    @Test
    void doneWithoutTextFieldIsAnErrorNotEmptyTranscript() {
        Rec rec = new Rec();
        StepFunStt.SseTranscript t = new StepFunStt.SseTranscript(rec);
        feed(t, "data: {\"type\":\"transcript.text.done\",\"usage\":{\"total_tokens\":3}}", "");
        assertNull(rec.done);
        assertTrue(rec.error != null && VoiceError.REPLY_MISSING.equals(rec.error.code()));
    }

    @Test
    void nonJsonDataFailsLoudly() {
        Rec rec = new Rec();
        StepFunStt.SseTranscript t = new StepFunStt.SseTranscript(rec);
        feed(t, "data: <html>bad gateway</html>", "");
        assertTrue(rec.error != null && rec.error.getMessage().contains("JSON"));
    }

    @Test
    void unknownEventsAreIgnoredUntilDone() {
        Rec rec = new Rec();
        StepFunStt.SseTranscript t = new StepFunStt.SseTranscript(rec);
        feed(t,
                "data: {\"type\":\"meta.heartbeat\",\"ok\":true}", "",
                "data: {\"type\":\"transcript.text.done\",\"text\":\"好\"}", "");
        assertEquals("好", rec.done);
        assertNull(rec.error);
    }

    @Test
    void composeUrlToleratesCommonShapes() {
        assertEquals("https://api.stepfun.com/v1/audio/asr/sse", StepFunStt.composeUrl(""));
        assertEquals("https://api.stepfun.com/v1/audio/asr/sse", StepFunStt.composeUrl("api.stepfun.com"));
        assertEquals("https://api.stepfun.com/v1/audio/asr/sse", StepFunStt.composeUrl("https://api.stepfun.com/v1"));
        assertEquals("https://x.example/v1/audio/asr/sse", StepFunStt.composeUrl("https://x.example/v1/audio/asr/sse"));
        assertEquals("http://127.0.0.1:8080/v1/audio/asr/sse", StepFunStt.composeUrl("http://127.0.0.1:8080/"));
    }
}
