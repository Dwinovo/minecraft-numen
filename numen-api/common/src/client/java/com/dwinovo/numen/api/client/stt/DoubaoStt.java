package com.dwinovo.numen.api.client.stt;

import com.google.gson.JsonObject;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 豆包语音(火山引擎)大模型实时语音识别:{@code /api/v3/sauc/bigmodel_async} 双向 WebSocket。
 * 文档给的三个入口里用优化版双向流式:识别结果变了才回包,不像 {@code bigmodel} 每收一包音频回一包;
 * 帧格式与鉴权两者一样。
 *
 * <p>这是第一个<b>真流式</b>的语音输入后端。{@link WhisperHttpStt} 那条路要等松开麦克风、
 * 打包整段 WAV、走完一次 HTTP 往返才出字;这里边采边发,说到一半服务端就把中间结果推回来,
 * 落在 {@link SttListener#onPartial} 上。
 *
 * <p>采集格式不用转:{@link SttAudio#FORMAT} 就是它要的 16kHz/16-bit/单声道裸 PCM,
 * 首帧里的采样率、位深、声道数都从那个常量取,不另写一份。
 *
 * <h2>凭据</h2>
 * 新版控制台发一个 API Key(UUID 那样的一串),填进 key 框就行,走 {@code X-Api-Key} 头。
 * 旧版控制台发的是 appid + access token 一对,这个端点也还认——写成 {@code appid:access_token}
 * 即可,有冒号就按旧版那两个头发。两种写法互不干扰:API Key 里不会有冒号。
 *
 * <p>resource id 走 model 那一栏(它真正的 {@code model_name} 恒等于 {@code bigmodel},没得选),
 * 预设里给按时长和按并发两档。
 */
public final class DoubaoStt implements SttBackend {

    /** 大模型流式识别的固定入口(优化版双向流式)。 */
    public static final String DEFAULT_URL = "wss://openspeech.bytedance.com/api/v3/sauc/bigmodel_async";
    /** 缺省资源档:流式识别 2.0 按时长。另一档是 {@code volc.seedasr.sauc.concurrent}(按并发)。 */
    public static final String DEFAULT_RESOURCE_ID = "volc.seedasr.sauc.duration";
    /** 这个端点只有这一个模型名,不进 UI。 */
    private static final String MODEL_NAME = "bigmodel";

    private final String url;
    private final String key;
    private final String resourceId;

    public DoubaoStt(String baseUrl, String apiKey, String resourceId) {
        this.url = baseUrl == null || baseUrl.isBlank() ? DEFAULT_URL : baseUrl.strip();
        this.key = apiKey == null ? "" : apiKey.strip();
        this.resourceId = resourceId == null || resourceId.isBlank()
                ? DEFAULT_RESOURCE_ID : resourceId.strip();
    }

    /**
     * 鉴权头。新版控制台一个 API Key 走 {@code X-Api-Key};旧版控制台的 {@code appid:access_token}
     * 拆成两个头。判据是有没有冒号——API Key 里不会有。
     */
    static Map<String, String> authHeaders(String key) {
        String s = key == null ? "" : key.strip();
        int colon = s.indexOf(':');
        if (colon < 0) {
            return Map.of("X-Api-Key", s);
        }
        return Map.of("X-Api-App-Key", s.substring(0, colon).strip(),
                "X-Api-Access-Key", s.substring(colon + 1).strip());
    }

    /** 首帧的会话参数。音频三项从 {@link SttAudio#FORMAT} 取,采集格式改了这里跟着改。 */
    static String sessionJson() {
        JsonObject audio = new JsonObject();
        audio.addProperty("format", "pcm");        // 裸 PCM,没有 WAV 头
        audio.addProperty("codec", "raw");
        audio.addProperty("rate", (int) SttAudio.FORMAT.getSampleRate());
        audio.addProperty("bits", SttAudio.FORMAT.getSampleSizeInBits());
        audio.addProperty("channel", SttAudio.FORMAT.getChannels());

        JsonObject request = new JsonObject();
        request.addProperty("model_name", MODEL_NAME);
        request.addProperty("enable_itn", true);     // "一百二十八" → "128"
        request.addProperty("enable_punc", true);    // 补标点
        request.addProperty("enable_ddc", true);     // 去掉"呃""那个"这类口癖
        request.addProperty("show_utterances", true);

        JsonObject root = new JsonObject();
        root.add("audio", audio);
        root.add("request", request);
        return root.toString();
    }

    @Override
    public SttSession open(SttListener listener) {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("X-Api-Resource-Id", resourceId);
        headers.put("X-Api-Request-Id", UUID.randomUUID().toString());
        headers.put("X-Api-Sequence", "-1");      // 文档要求的固定值
        headers.putAll(authHeaders(key));
        return new StreamingSession(describe(), URI.create(url), headers, new Stream(), listener);
    }

    @Override
    public String describe() {
        return "doubao-realtime(" + url + ", resource=" + resourceId
                + ", auth=" + String.join("+", new java.util.TreeSet<>(authHeaders(key).keySet())) + ")";
    }

    /**
     * 一次流式识别的协议。全是二进制帧,每帧带序号,序号就是帧排进发送链的次序。
     *
     * <h2>为什么攥着一块不发</h2>
     * 结束信号是"最后一包"这个标志位,得挂在一块真音频上。采集层只会先喂若干块、再说一声
     * 结束,不会预告哪块是最后一块——所以 {@link #audio} 总是发上一块、留住当前这块,
     * {@link #finish} 时把留住的那块带着标志发走。代价是固定晚 100ms(一块的时长)。
     */
    static final class Stream implements StreamingSession.Protocol {

        private int seq = 1;
        private byte[] held;
        private String text = "";

        @Override
        public String service() {
            return DoubaoFrames.SERVICE;
        }

        @Override
        public List<StreamingSession.Frame> opening() {
            return List.of(StreamingSession.Frame.binary(DoubaoFrames.fullClientRequest(seq++, sessionJson())));
        }

        @Override
        public List<StreamingSession.Frame> audio(byte[] pcm) {
            byte[] block = held;
            held = pcm;
            return block == null ? List.of()
                    : List.of(StreamingSession.Frame.binary(DoubaoFrames.audioRequest(seq++, block, false)));
        }

        @Override
        public List<StreamingSession.Frame> finish() {
            byte[] tail = held == null ? new byte[0] : held;
            held = null;
            return List.of(StreamingSession.Frame.binary(DoubaoFrames.audioRequest(seq++, tail, true)));
        }

        @Override
        public void receive(StreamingSession.Frame message, StreamingSession.Replies replies) {
            if (message.binary() == null) {
                return;
            }
            DoubaoFrames.Reply reply = DoubaoFrames.parse(message.binary());
            if (reply.error() != null) {
                replies.fail(reply.error());
                return;
            }
            if (reply.text() != null) {
                text = reply.text();
            }
            if (reply.last()) {
                replies.done(text);
            } else if (reply.text() != null && !reply.text().isEmpty()) {
                replies.partial(reply.text());
            }
        }
    }
}
