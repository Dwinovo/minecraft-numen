package com.dwinovo.numen.api.client.stt;

import com.dwinovo.numen.api.client.voice.VoiceError;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 阿里云百炼(DashScope)实时语音识别:{@code /api-ws/v1/inference} 双向 WebSocket。
 *
 * <p>控制指令走文本帧({@code run-task} / {@code finish-task}),音频走二进制帧,识别结果以
 * {@code result-generated} 事件推回来。{@code sentence_end} 区分中间结果和定稿的句子——
 * 这就是 {@link SttListener#onPartial} 与 {@link SttListener#onFinal} 的分界。
 *
 * <h2>模型选的是专用 ASR,不是对话模型</h2>
 * 百炼的 {@code qwen-audio-3.0-realtime-flash} 是<b>实时对话</b>模型,它会理解你说的话并回答;
 * 拿它的输入转写侧当语音识别用属于借道。这里用官方当前推荐的专用流式识别模型
 * {@link #DEFAULT_MODEL},换 {@code fun-asr-realtime} 系列也是同一套协议,改 model 即可。
 *
 * <p>音频不用转:{@link SttAudio#FORMAT} 就是 16kHz/16-bit/单声道裸 PCM,首帧里的格式与采样率
 * 都从那个常量取。
 */
public final class DashScopeStt implements SttBackend {
    /** 界面上说的服务名(商标,不翻译)。 */
    private static final String SERVICE = "DashScope STT";


    /** 实时识别的固定入口。带业务空间专属域名的账号可在设置里覆盖。 */
    public static final String DEFAULT_URL = "wss://dashscope.aliyuncs.com/api-ws/v1/inference";
    /** 官方当前推荐的流式识别模型。 */
    public static final String DEFAULT_MODEL = "qwen-audio-3.0-asr-flash-streaming";

    private final String url;
    private final String apiKey;
    private final String model;

    public DashScopeStt(String baseUrl, String apiKey, String model) {
        this.url = baseUrl == null || baseUrl.isBlank() ? DEFAULT_URL : baseUrl.strip();
        this.apiKey = apiKey == null ? "" : apiKey.strip();
        this.model = model == null || model.isBlank() ? DEFAULT_MODEL : model.strip();
    }

    /** {@code run-task}:开任务并交待音频格式。格式三项从 {@link SttAudio#FORMAT} 取。 */
    static String runTask(String taskId, String model) {
        JsonObject header = new JsonObject();
        header.addProperty("action", "run-task");
        header.addProperty("task_id", taskId);
        header.addProperty("streaming", "duplex");

        JsonObject parameters = new JsonObject();
        parameters.addProperty("format", "pcm");
        parameters.addProperty("sample_rate", (int) SttAudio.FORMAT.getSampleRate());

        JsonObject payload = new JsonObject();
        payload.addProperty("task_group", "audio");
        payload.addProperty("task", "asr");
        payload.addProperty("function", "recognition");
        payload.addProperty("model", model);
        payload.add("parameters", parameters);
        payload.add("input", new JsonObject());

        JsonObject root = new JsonObject();
        root.add("header", header);
        root.add("payload", payload);
        return root.toString();
    }

    /** {@code finish-task}:告诉服务端没有音频了,它把剩下的结果吐完再回 {@code task-finished}。 */
    static String finishTask(String taskId) {
        JsonObject header = new JsonObject();
        header.addProperty("action", "finish-task");
        header.addProperty("task_id", taskId);
        header.addProperty("streaming", "duplex");

        JsonObject payload = new JsonObject();
        payload.add("input", new JsonObject());

        JsonObject root = new JsonObject();
        root.add("header", header);
        root.add("payload", payload);
        return root.toString();
    }

    /** 服务端事件里我们认的那几样。 */
    record Event(String name, String text, boolean sentenceEnd, String error) {}

    /** 读一条服务端事件。读不懂当作"没这条",不当错——心跳等无关事件本来就该忽略。 */
    static Event readEvent(String json) {
        try {
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            JsonObject header = root.getAsJsonObject("header");
            String name = header.has("event") ? header.get("event").getAsString() : "";
            if ("task-failed".equals(name)) {
                String code = header.has("error_code") ? header.get("error_code").getAsString() : "?";
                String message = header.has("error_message")
                        ? header.get("error_message").getAsString() : "";
                return new Event(name, null, false, code + (message.isBlank() ? "" : ": " + message));
            }
            if (!"result-generated".equals(name) || !root.has("payload")) {
                return new Event(name, null, false, null);
            }
            JsonObject output = root.getAsJsonObject("payload").getAsJsonObject("output");
            if (output == null || !output.has("sentence")) {
                return new Event(name, null, false, null);
            }
            JsonObject sentence = output.getAsJsonObject("sentence");
            // 心跳包也长这样,但没有文字——别让它把已有的转写覆盖成空
            String text = sentence.has("text") && !sentence.get("text").isJsonNull()
                    ? sentence.get("text").getAsString() : null;
            boolean end = sentence.has("sentence_end") && sentence.get("sentence_end").getAsBoolean();
            return new Event(name, text, end, null);
        } catch (RuntimeException e) {
            return new Event("", null, false, null);
        }
    }

    @Override
    public SttSession open(SttListener listener) {
        return new StreamingSession(describe(), URI.create(url), Map.of("Authorization", "Bearer " + apiKey),
                new Task(model), listener);
    }

    @Override
    public String describe() {
        return "dashscope-realtime-asr(" + url + ", model=" + model + ")";
    }

    /**
     * 一次识别任务的协议。控制指令走文本帧,音频走二进制帧;协议要求收到 {@code task-started} 才许发音频。
     * 一次录音可能被切成好几句,定稿的句子按顺序攒起来,正在改的那一句接在后面一起显示。
     */
    static final class Task implements StreamingSession.Protocol {

        private final String taskId = UUID.randomUUID().toString();
        private final String model;
        private final StringBuilder finalized = new StringBuilder();

        Task(String model) {
            this.model = model;
        }

        @Override
        public String service() {
            return SERVICE;
        }

        @Override
        public List<StreamingSession.Frame> opening() {
            return List.of(StreamingSession.Frame.text(runTask(taskId, model)));
        }

        @Override
        public boolean awaitsReady() {
            return true;
        }

        @Override
        public List<StreamingSession.Frame> audio(byte[] pcm) {
            return List.of(StreamingSession.Frame.binary(pcm));
        }

        @Override
        public List<StreamingSession.Frame> finish() {
            return List.of(StreamingSession.Frame.text(finishTask(taskId)));
        }

        @Override
        public void receive(StreamingSession.Frame message, StreamingSession.Replies replies) {
            Event event = readEvent(message.text() == null ? "" : message.text());
            if (event.error() != null) {
                replies.fail(VoiceError.of(VoiceError.API, SERVICE, event.error()));
                return;
            }
            switch (event.name()) {
                case "task-started" -> replies.ready();
                case "task-finished" -> replies.done(finalized.toString().strip());
                case "result-generated" -> {
                    if (event.text() == null) {
                        return;                      // 心跳:没带文字,什么都别动
                    }
                    if (event.sentenceEnd()) {
                        finalized.append(event.text());
                        replies.partial(finalized.toString());
                    } else {
                        // 定稿的部分 + 正在改的这句,合起来才是"现在听到了什么"
                        replies.partial(finalized + event.text());
                    }
                }
                default -> { /* session 级别的其它事件与识别无关 */ }
            }
        }
    }
}
