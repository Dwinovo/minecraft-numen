package com.dwinovo.numen.api.client.stt;

import com.dwinovo.numen.api.client.voice.VoiceHttp;
import com.dwinovo.numen.api.data.ModLanguageData.Keys;

import java.util.List;
import java.util.stream.Collectors;

/**
 * 语音识别的接法,一种协议一条 {@link Entry}:要不要 key、key 那一栏写什么提示、怎么造出 {@link SttBackend}。
 * {@code stt.json} 里每家服务商的 {@code backend} 就是这里的 id;服务商走已有的协议只加数据,
 * <b>新协议 = 写它的 {@link SttBackend}(整段上传的是 {@link BatchStt}),在这里加一条</b>。
 */
public final class SttBackends {

    /** 地址、这台电脑上的 key、模型 → 后端。 */
    public interface Maker {
        SttBackend make(String baseUrl, String apiKey, String model);
    }

    /**
     * 一种接法。
     *
     * @param id         {@code stt.json} 里 {@code backend} 写的那个标识
     * @param needsKey   没有 key 就用不了;自建的 whisper 兼容端点常常无鉴权,所以那一种可以不填
     * @param takesModel 请求里带不带模型;不带的,设置里没有那一栏
     * @param keyHint    key 那一栏空着时的提示(语言键);空串是没有
     */
    public record Entry(String id, boolean needsKey, boolean takesModel, String keyHint, Maker maker) {}

    /**
     * OpenAI 兼容的转写端点:官方、硅基流动、Groq 等一票服务都是这套,{@code stt.json} 里没写 {@code backend} 的也按它接。
     * 背后可以是任何一家,报错里只说是语音识别;地址留空用硅基流动(国内直连)。
     */
    public static final Entry DEFAULT = new Entry("whisper-http", false, true, "", (base, key, model) -> new FileUploadStt("STT",
            VoiceHttp.v1Url(base, "https://api.siliconflow.cn", "/audio/transcriptions"), key, model));

    private static final List<Entry> ALL = List.of(
            DEFAULT,
            new Entry("doubao", true, true, Keys.STT_DOUBAO_KEY_PLACEHOLDER, DoubaoStt::new),
            new Entry("dashscope", true, true, "", DashScopeStt::new),
            new Entry("stepfun-asr", true, true, "", StepFunStt::new),
            new Entry("stepfun-realtime", true, true, "", StepFunRealtimeStt::new),
            new Entry("mimo-asr", true, true, "", MimoStt::new),
            // 上限 8 MiB、120 秒;录音最长 60 秒(见 MicrophoneManager),装得下。https://api-docs.deepseek.com/zh-cn/guides/asr
            new Entry("deepseek", true, false, "", (base, key, model) -> new FileUploadStt("DeepSeek ASR",
                    VoiceHttp.v1Url(base, "https://api.deepseek.com", "/tools/asr"), key, "")));

    private SttBackends() {}

    /** 标识对应的接法;表里没有是 {@code null}。 */
    public static Entry find(String id) {
        for (Entry e : ALL) {
            if (e.id().equals(id)) {
                return e;
            }
        }
        return null;
    }

    /** 认得的标识,给日志列出来。 */
    static String ids() {
        return ALL.stream().map(Entry::id).collect(Collectors.joining(", "));
    }
}
