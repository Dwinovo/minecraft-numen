package com.dwinovo.numen.api.client.voice;

import com.dwinovo.numen.api.voice.VoiceProfile;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 语音合成服务那张表:标识不重、认不得的按缺省那一家接、每一家都造得出后端。 */
class TtsBackendsTest {

    @Test
    void idsAreUnique() {
        Set<String> ids = new HashSet<>();
        for (TtsBackends.Entry e : TtsBackends.all()) {
            assertTrue(ids.add(e.id()), e.id());
        }
    }

    @Test
    void anIdTheTableDoesNotHaveIsTakenAsTheDefaultBackend() {
        assertEquals(VoiceProfile.DEFAULT_BACKEND, TtsBackends.of("mystery").id());
        assertEquals(VoiceProfile.DEFAULT_BACKEND, TtsBackends.of(VoiceProfile.read("{}").backend()).id());
    }

    @Test
    void everyEntryBuildsItsBackendFromAProfileThatNamesIt() {
        for (TtsBackends.Entry e : TtsBackends.all()) {
            VoiceProfile profile = VoiceProfile.read("{\"backend\":\"" + e.id() + "\",\"voice\":\"v\"}");
            TtsBackend backend = new SpokenVoice(profile, "super-secret-key").createBackend();
            assertFalse(backend.describe().contains("super-secret-key"), e.id());
        }
    }

    @Test
    void aServiceNeedsAKeyExactlyWhenItsFormHasTheKeyField() {
        assertTrue(TtsBackends.of("doubao").needsKey());
        assertTrue(TtsBackends.of("deepseek").needsKey());
        assertFalse(TtsBackends.of("gpt_sovits").needsKey(), "本地推理服务不用 key");
    }

    @Test
    void aVoiceLeftOnItsServicesDefaultIsListedByTheDefaultItUses() {
        assertEquals(DoubaoTts.DEFAULT_RESOURCE_ID, listed("{\"backend\":\"doubao\",\"voice\":\"v\"}"));
        assertEquals(DashScopeTts.DEFAULT_MODEL, listed("{\"backend\":\"dashscope\"}"));
        assertEquals(MimoTts.DEFAULT_MODEL, listed("{\"backend\":\"mimo\"}"));
        assertEquals(DeepSeekTts.DEFAULT_VOICE, listed("{\"backend\":\"deepseek\"}"));
        assertEquals("seed-tts-1.0", listed("{\"backend\":\"doubao\",\"model\":\"seed-tts-1.0\",\"voice\":\"v\"}"));
    }

    private static String listed(String json) {
        VoiceProfile profile = VoiceProfile.read(json);
        return TtsBackends.of(profile.backend()).listed().apply(profile);
    }

    @Test
    void theTwoDoubaoGenerationsAreSeparateBackends() {
        VoiceProfile v3 = VoiceProfile.read("{\"backend\":\"doubao_3\",\"voice\":\"v\"}");
        VoiceProfile v2 = VoiceProfile.read("{\"backend\":\"doubao\",\"voice\":\"v\"}");

        assertTrue(new SpokenVoice(v3, "k").createBackend() instanceof DoubaoTts3);
        assertTrue(new SpokenVoice(v2, "k").createBackend() instanceof DoubaoTts);
    }

    @Test
    void deepseekUsesTheSameFieldsAsEveryOtherService() {
        TtsBackends.Entry deepseek = TtsBackends.of("deepseek");
        assertEquals("deepseek", deepseek.id());
        assertTrue(deepseek.needsKey());
        assertEquals(List.of(TtsBackends.Part.KEY, TtsBackends.Part.MODEL, TtsBackends.Part.VOICE),
                deepseek.fields().stream().map(TtsBackends.Field::part).toList(),
                "和别家一样:Key、模型、音色三栏");
        TtsBackends.Field modelField = deepseek.fields().stream()
                .filter(f -> f.part() == TtsBackends.Part.MODEL).findFirst().orElseThrow();
        assertEquals(DeepSeekTts.DEFAULT_MODEL, modelField.placeholder(), "模型栏给一个占位 id");
        assertEquals(DeepSeekTts.DEFAULT_BASE, deepseek.defaultUrl());
        int at = TtsBackends.all().indexOf(deepseek);
        assertTrue(at > 0, "DeepSeek 在表里");
        assertEquals(VoiceProfile.DEFAULT_BACKEND, TtsBackends.all().get(at - 1).id(),
                "排在 OpenAI 兼容那一家后面");
        assertEquals("tide", deepseek.listed().apply(VoiceProfile.read("{\"backend\":\"deepseek\",\"voice\":\"tide\"}")));
    }
}
