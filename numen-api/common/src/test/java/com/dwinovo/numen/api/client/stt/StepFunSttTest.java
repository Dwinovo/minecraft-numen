package com.dwinovo.numen.api.client.stt;

import com.dwinovo.numen.api.client.voice.VoiceError;
import org.junit.jupiter.api.Test;

import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 阶跃 ASR 的 SSE 解析。
 *
 * <p>解析层的要紧处与豆包同一条纪律:读不懂只能往"出错"倒——done 缺文本字段、
 * 流结束没有 done、data 不是 JSON,都必须是明确的错误,不能悄悄变成空转写。
 */
class StepFunSttTest {

    private static final StepFunStt STT = new StepFunStt("", "k", "m");

    private static VoiceError fails(String... lines) {
        return assertThrows(VoiceError.class, () -> STT.transcript(Stream.of(lines)));
    }

    /** 线上实际回来的样子(12-16 实测):只有 data 行,类型在 JSON 的 type 里。 */
    @Test
    void theWireShapeYieldsTheDoneText() {
        assertEquals("帮我去砍 10 个橡木。", STT.transcript(Stream.of(
                "data: {\"type\":\"transcript.text.delta\",\"meta\":{\"session_id\":\"s\",\"timestamp\":1},\"delta\":\"帮我去砍 \",\"start_time\":0,\"end_time\":0}", "",
                "data: {\"type\":\"transcript.text.delta\",\"meta\":{\"session_id\":\"s\",\"timestamp\":2},\"delta\":\"10 个橡木。\",\"start_time\":0,\"end_time\":0}", "",
                "data: {\"type\":\"transcript.text.done\",\"meta\":{\"session_id\":\"s\",\"timestamp\":3},\"text\":\"帮我去砍 10 个橡木。\",\"usage\":{\"type\":\"tokens\",\"total_tokens\":135}}", "")));
    }

    @Test
    void errorEventReportsItsMessage() {
        VoiceError e = fails("data: {\"type\":\"error\",\"meta\":{\"session_id\":\"s\",\"timestamp\":1},\"message\":\"quota exceeded\"}", "");
        assertEquals(VoiceError.API, e.code());
        assertTrue(e.getMessage().contains("quota exceeded"));
    }

    @Test
    void streamEndingWithoutDoneIsAnError() {
        assertTrue(fails("data: {\"type\":\"transcript.text.delta\",\"delta\":\"半截\"}", "").getMessage().contains("done"));
    }

    @Test
    void doneWithoutTextFieldIsAnErrorNotEmptyTranscript() {
        assertEquals(VoiceError.REPLY_MISSING,
                fails("data: {\"type\":\"transcript.text.done\",\"usage\":{\"total_tokens\":3}}", "").code());
    }

    @Test
    void nonJsonDataFailsLoudly() {
        assertTrue(fails("data: <html>bad gateway</html>", "").getMessage().contains("JSON"));
    }

    @Test
    void unknownEventsAreIgnoredUntilDone() {
        assertEquals("好", STT.transcript(Stream.of(
                "data: {\"type\":\"meta.heartbeat\",\"ok\":true}", "",
                "data: {\"type\":\"transcript.text.done\",\"text\":\"好\"}", "")));
    }
}
