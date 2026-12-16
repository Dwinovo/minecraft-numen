package com.dwinovo.numen.api.client.stt;

import com.dwinovo.numen.api.client.voice.VoiceError;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 阶跃星辰(StepFun)实时语音识别:{@code wss://api.stepfun.com/v1/realtime/asr/stream} 双向 WebSocket。
 *
 * <p>与 {@link StepFunStt} 的 HTTP+SSE 批量接口不同,这里边采边发 {@code input_audio_buffer.append},
 * 识别结果以 {@code conversation.item.input_audio_transcription.delta} 持续推回来;松开麦克风时发
 * {@code input_audio_buffer.commit},{@code ...completed} 的 {@code transcript} 是定稿。
 *
 * <p>每条 delta 带两段字:{@code text} 是到此刻服务端已经认定的全文(累计,整体替换),{@code stash} 是紧跟其后、
 * 还可能被改掉的尾巴。此刻听到了什么是两段接起来——只看 {@code text} 会比说话晚好几秒。
 * 采集格式(16k/16bit/单声道 s16le,{@link SttAudio#FORMAT})与它的 pcm 格式声明逐项一致,零转换。
 */
public final class StepFunRealtimeStt implements SttBackend {
    /** 界面上说的服务名(商标,不翻译)。 */
    private static final String SERVICE = "StepFun ASR";

    /** 双向流式识别的固定入口。 */
    public static final String DEFAULT_URL = "wss://api.stepfun.com/v1/realtime/asr/stream";
    /** 官方当前推荐的流式模型。 */
    public static final String DEFAULT_MODEL = "stepaudio-2.5-asr-stream";

    private final String url;
    private final String apiKey;
    private final String model;

    public StepFunRealtimeStt(String baseUrl, String apiKey, String model) {
        this.url = baseUrl == null || baseUrl.isBlank() ? DEFAULT_URL : baseUrl.strip();
        this.apiKey = apiKey == null ? "" : apiKey.strip();
        this.model = model == null || model.isBlank() ? DEFAULT_MODEL : model.strip();
    }

    /**
     * 开场的 {@code session.update}:音频格式从 {@link SttAudio#FORMAT} 取。不发 {@code turn_detection}——服务端就不做
     * 静音断句,一次按住说话只出一段,收尾只由松手时的 commit 触发。不发 language:会话缺省是 zh,说英文也照样认得出。
     */
    static String sessionUpdate(String eventId, String model) {
        JsonObject format = new JsonObject();
        format.addProperty("type", "pcm");
        format.addProperty("codec", "pcm_s16le");
        format.addProperty("rate", (int) SttAudio.FORMAT.getSampleRate());
        format.addProperty("bits", SttAudio.FORMAT.getSampleSizeInBits());
        format.addProperty("channel", SttAudio.FORMAT.getChannels());

        JsonObject transcription = new JsonObject();
        transcription.addProperty("model", model);
        transcription.addProperty("enable_itn", true);

        JsonObject input = new JsonObject();
        input.add("format", format);
        input.add("transcription", transcription);

        JsonObject audio = new JsonObject();
        audio.add("input", input);

        JsonObject session = new JsonObject();
        session.add("audio", audio);

        JsonObject root = new JsonObject();
        root.addProperty("event_id", eventId);
        root.addProperty("type", "session.update");
        root.add("session", session);
        return root.toString();
    }

    /** 一帧音频:{@code input_audio_buffer.append},音频是裸 PCM 的 Base64。 */
    static String appendAudio(String eventId, byte[] pcm) {
        JsonObject root = new JsonObject();
        root.addProperty("event_id", eventId);
        root.addProperty("type", "input_audio_buffer.append");
        root.addProperty("audio", Base64.getEncoder().encodeToString(pcm));
        return root.toString();
    }

    /** 录音结束:{@code input_audio_buffer.commit},要求服务端吐完整转录。 */
    static String commit(String eventId) {
        JsonObject root = new JsonObject();
        root.addProperty("event_id", eventId);
        root.addProperty("type", "input_audio_buffer.commit");
        return root.toString();
    }

    /** 服务端事件里我们认的那几样。 */
    record Event(String type, String text, String stash, String transcript, String error) {}

    /** 读一条服务端事件。读不懂当作没这条,不把一次正常录音判死;错误另有 error 字段。 */
    static Event readEvent(String json) {
        try {
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            String type = string(root, "type");
            if (type == null) {
                return new Event("", null, null, null, null);
            }
            return switch (type) {
                case "error" -> {
                    JsonObject err = root.has("error") && root.get("error").isJsonObject()
                            ? root.getAsJsonObject("error") : new JsonObject();
                    String code = string(err, "code");
                    String message = string(err, "message");
                    yield new Event(type, null, null, null, (code == null || code.isBlank() ? "?" : code)
                            + (message == null || message.isBlank() ? "" : ": " + message));
                }
                case "conversation.item.input_audio_transcription.delta" ->
                        new Event(type, string(root, "text"), string(root, "stash"), null, null);
                case "conversation.item.input_audio_transcription.completed" ->
                        new Event(type, null, null, string(root, "transcript"), null);
                default -> new Event(type, null, null, null, null);
            };
        } catch (RuntimeException e) {
            return new Event("", null, null, null, null);
        }
    }

    private static String string(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : null;
    }

    @Override
    public SttSession open(SttListener listener) {
        return new StreamingSession(describe(), URI.create(url), Map.of("Authorization", "Bearer " + apiKey),
                new Stream(model), listener);
    }

    @Override
    public String describe() {
        return "stepfun-realtime-asr(" + url + ", model=" + model + ")";
    }

    /** 一次流式识别的协议:全是文本帧,音频 Base64 装在 {@code append} 里。 */
    static final class Stream implements StreamingSession.Protocol {

        private final String model;

        Stream(String model) {
            this.model = model;
        }

        @Override
        public String service() {
            return SERVICE;
        }

        @Override
        public List<StreamingSession.Frame> opening() {
            return List.of(StreamingSession.Frame.text(sessionUpdate(UUID.randomUUID().toString(), model)));
        }

        @Override
        public List<StreamingSession.Frame> audio(byte[] pcm) {
            return List.of(StreamingSession.Frame.text(appendAudio(UUID.randomUUID().toString(), pcm)));
        }

        @Override
        public List<StreamingSession.Frame> finish() {
            return List.of(StreamingSession.Frame.text(commit(UUID.randomUUID().toString())));
        }

        @Override
        public void receive(StreamingSession.Frame message, StreamingSession.Replies replies) {
            Event event = readEvent(message.text() == null ? "" : message.text());
            if (event.error() != null) {
                replies.fail(VoiceError.of(VoiceError.API, SERVICE, event.error()));
                return;
            }
            switch (event.type()) {
                case "conversation.item.input_audio_transcription.delta" -> {
                    String heard = (event.text() == null ? "" : event.text()) + (event.stash() == null ? "" : event.stash());
                    if (!heard.isEmpty()) {
                        replies.partial(heard);
                    }
                }
                case "conversation.item.input_audio_transcription.completed" -> {
                    if (event.transcript() == null) {
                        replies.fail(VoiceError.of(VoiceError.REPLY_MISSING, SERVICE, "transcript"));
                    } else {
                        replies.done(event.transcript());
                    }
                }
                default -> { /* 会话与缓冲区事件:与文字无关 */ }
            }
        }
    }
}
