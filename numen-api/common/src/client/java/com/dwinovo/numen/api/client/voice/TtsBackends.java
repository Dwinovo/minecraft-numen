package com.dwinovo.numen.api.client.voice;

import com.dwinovo.numen.api.data.ModLanguageData.Keys;
import com.dwinovo.numen.api.voice.VoiceProfile;

import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * 这台电脑接得上的语音合成服务,一家一条 {@link Entry}:叫什么、默认地址、表单上有哪几栏、怎么造出 {@link TtsBackend}。
 * 声线条目里的 {@code backend} 就是这里的 id;设置里的下拉、表单的行、列表上的那行摘要、出声时用哪个实现,
 * 都从这张表读。<b>加一家 = 写它的 {@link TtsBackend},在这里加一条</b>。
 */
public final class TtsBackends {

    /** 表单上一栏编辑的是声线的哪一样。{@link #KEY} 不在条目里,在这台电脑的钥匙串里。 */
    public enum Part { KEY, GROUP, MODEL, VOICE, REF_AUDIO, PROMPT_TEXT, TEXT_LANG }

    /**
     * 表单上的一栏。
     *
     * @param labelKey    这一栏叫什么(语言键)——同一样东西各家叫法不同(音色、voice_id、资源 ID)
     * @param placeholder 空着时显示的示例;写的是语言键就按当前语言翻,否则原样显示;空串是不显示
     */
    public record Field(Part part, String labelKey, String placeholder) {}

    /**
     * 一家语音合成服务。
     *
     * @param id         声线条目里 {@code backend} 写的那个标识
     * @param labelKey   设置里显示的名字(语言键)
     * @param defaultUrl 官方端点,新建声线时预填
     * @param fields     表单上这一家要填的栏,按显示的顺序
     * @param listed     列表上那行摘要拿什么来认这条声线;那一栏留空而这一家有缺省的,给实际用的那个
     * @param maker      声线条目加这台电脑上的 key → 后端
     */
    public record Entry(String id, String labelKey, String defaultUrl, List<Field> fields,
                        Function<VoiceProfile, String> listed, BiFunction<VoiceProfile, String, TtsBackend> maker) {

        /** 这一家要不要 key:表单上有那一栏就是要。 */
        public boolean needsKey() {
            return fields.stream().anyMatch(f -> f.part() == Part.KEY);
        }
    }

    private static final List<Entry> ALL = List.of(
            new Entry(VoiceProfile.DEFAULT_BACKEND, Keys.VOICE_BACKEND_OPENAI, OpenAiCompatibleTts.DEFAULT_BASE,
                    List.of(new Field(Part.KEY, Keys.VOICE_FORM_KEY_OPENAI, "sk-…"),
                            new Field(Part.MODEL, Keys.VOICE_FORM_MODEL, "FunAudioLLM/CosyVoice2-0.5B"),
                            new Field(Part.VOICE, Keys.VOICE_FORM_VOICE, "FunAudioLLM/CosyVoice2-0.5B:alex")),
                    VoiceProfile::model,
                    (p, key) -> new OpenAiCompatibleTts(p.url(), key, p.model(), p.voice())),
            new Entry("deepseek", Keys.VOICE_BACKEND_DEEPSEEK, DeepSeekTts.DEFAULT_BASE,
                    List.of(new Field(Part.KEY, Keys.VOICE_FORM_KEY_DEEPSEEK, "sk-…"),
                            new Field(Part.MODEL, Keys.VOICE_FORM_MODEL, DeepSeekTts.DEFAULT_MODEL),
                            new Field(Part.VOICE, Keys.VOICE_FORM_VOICE, "stella / tide")),
                    p -> DeepSeekTts.voiceOf(p.voice()),
                    (p, key) -> new DeepSeekTts(p.url(), key, p.voice())),
            new Entry("gpt_sovits", Keys.VOICE_BACKEND_SOVITS, GptSovitsTts.DEFAULT_BASE,
                    List.of(new Field(Part.REF_AUDIO, Keys.VOICE_FORM_REF, "D:/refs/voice.wav"),
                            new Field(Part.PROMPT_TEXT, Keys.VOICE_FORM_PROMPT, ""),
                            new Field(Part.TEXT_LANG, Keys.VOICE_FORM_LANG, "zh")),
                    VoiceProfile::refAudio,
                    (p, key) -> new GptSovitsTts(p.url(), p.refAudio(), p.promptText(), p.textLang())),
            new Entry("minimax", Keys.VOICE_BACKEND_MINIMAX, MiniMaxTts.DEFAULT_BASE,
                    List.of(new Field(Part.KEY, Keys.VOICE_FORM_KEY_MINIMAX, "eyJ…"),
                            new Field(Part.GROUP, Keys.VOICE_FORM_GROUP, ""),
                            new Field(Part.MODEL, Keys.VOICE_FORM_MINIMAX_MODEL, MiniMaxTts.DEFAULT_MODEL),
                            new Field(Part.VOICE, Keys.VOICE_FORM_MINIMAX_VOICE, "male-qn-qingse")),
                    VoiceProfile::voice,
                    (p, key) -> new MiniMaxTts(p.url(), key, p.groupId(), p.model(), p.voice())),
            new Entry("fish_audio", Keys.VOICE_BACKEND_FISH, FishAudioTts.DEFAULT_BASE,
                    List.of(new Field(Part.KEY, Keys.VOICE_FORM_KEY_FISH, "sk-…"),
                            new Field(Part.VOICE, Keys.VOICE_FORM_REFERENCE, Keys.VOICE_FISH_REF_PLACEHOLDER),
                            new Field(Part.MODEL, Keys.VOICE_FORM_FISH_MODEL, "s1 / s2.1-pro-free")),
                    VoiceProfile::voice,
                    (p, key) -> new FishAudioTts(p.url(), key, p.voice(), p.model())),
            new Entry("dashscope", Keys.VOICE_BACKEND_DASHSCOPE, DashScopeTts.DEFAULT_BASE,
                    List.of(new Field(Part.KEY, Keys.VOICE_FORM_KEY_DASHSCOPE, "sk-…"),
                            new Field(Part.MODEL, Keys.VOICE_FORM_DASHSCOPE_MODEL, DashScopeTts.DEFAULT_MODEL),
                            new Field(Part.VOICE, Keys.VOICE_FORM_DASHSCOPE_VOICE, DashScopeTts.DEFAULT_VOICE)),
                    p -> DashScopeTts.modelOf(p.model()),
                    (p, key) -> new DashScopeTts(p.url(), key, p.model(), p.voice())),
            new Entry("mimo", Keys.VOICE_BACKEND_MIMO, MimoChat.DEFAULT_BASE,
                    List.of(new Field(Part.KEY, Keys.VOICE_FORM_KEY_MIMO, "sk-…"),
                            new Field(Part.MODEL, Keys.VOICE_FORM_MIMO_MODEL, MimoTts.DEFAULT_MODEL),
                            new Field(Part.VOICE, Keys.VOICE_FORM_MIMO_VOICE, MimoTts.DEFAULT_VOICE)),
                    p -> MimoTts.modelOf(p.model()),
                    (p, key) -> new MimoTts(p.url(), key, p.model(), p.voice())),
            new Entry("doubao", Keys.VOICE_BACKEND_DOUBAO, DoubaoTts.DEFAULT_BASE,
                    List.of(new Field(Part.KEY, Keys.VOICE_FORM_KEY_DOUBAO, ""),
                            new Field(Part.MODEL, Keys.VOICE_FORM_DOUBAO_RESOURCE, DoubaoTts.DEFAULT_RESOURCE_ID),
                            new Field(Part.VOICE, Keys.VOICE_FORM_DOUBAO_SPEAKER, "zh_female_…_bigtts")),
                    p -> DoubaoTts.resourceOf(p.model()),
                    (p, key) -> new DoubaoTts(p.url(), key, p.model(), p.voice())),
            new Entry("doubao_3", Keys.VOICE_BACKEND_DOUBAO_3, DoubaoTts3.DEFAULT_BASE,
                    List.of(new Field(Part.KEY, Keys.VOICE_FORM_KEY_DOUBAO, ""),
                            new Field(Part.VOICE, Keys.VOICE_FORM_DOUBAO_SPEAKER, "multi_female_tuanzi_v3_uranus_bigtts"),
                            new Field(Part.MODEL, Keys.VOICE_FORM_MODEL, DoubaoTts3.DEFAULT_MODEL)),
                    VoiceProfile::voice,
                    (p, key) -> new DoubaoTts3(p.url(), key, p.model(), p.voice())));

    private TtsBackends() {}

    /** 全部,按设置里下拉的顺序。 */
    public static List<Entry> all() {
        return ALL;
    }

    /** 条目里写的 {@code backend} 是哪一家;这里没有的标识按 {@link VoiceProfile#DEFAULT_BACKEND} 那一家接。 */
    public static Entry of(String id) {
        Entry known = find(id);
        return known != null ? known : find(VoiceProfile.DEFAULT_BACKEND);
    }

    private static Entry find(String id) {
        for (Entry e : ALL) {
            if (e.id().equals(id)) {
                return e;
            }
        }
        return null;
    }
}
