package com.dwinovo.numen.api.client.stt;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.client.voice.VoiceError;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 阶跃星辰(StepFun)实时语音识别:{@code wss://api.stepfun.com/v1/realtime/asr/stream} 双向 WebSocket。
 *
 * <p>与 {@link StepFunStt} 的 HTTP+SSE 批量接口不同,这里边采边发
 * {@code input_audio_buffer.append},识别结果以
 * {@code conversation.item.input_audio_transcription.delta} 持续推回来并落在
 * {@link SttListener#onPartial} 上;松开麦克风时发 {@code input_audio_buffer.commit},
 * 等 {@code ...completed} 的完整文本作为最终结果。不开 {@code server_vad},收尾只由
 * {@code finish()} 的 commit 触发,结果一段录音只对应一个对话项。
 *
 * <p>推荐模型 {@code stepaudio-2.5-asr-stream} 的 delta.text 是累计全文,整体替换;
 * 文档标为逐步废弃的 {@code step-asr-1.1-stream} 的 delta.text 是增量片段,按序拼起来。
 * 两者的 completed.transcript 都是权威全量结果。我们的采集格式
 * (16k/16bit/单声道 s16le,{@link SttAudio#FORMAT})与文档的 pcm 格式声明逐项一致,零转换。
 */
public final class StepFunRealtimeStt implements SttBackend {
    /** 界面上说的服务名(商标,不翻译)。 */
    private static final String SERVICE = "StepFun ASR";

    /** 双向流式识别的固定入口。 */
    public static final String DEFAULT_URL = "wss://api.stepfun.com/v1/realtime/asr/stream";
    /** 官方当前推荐的流式模型。 */
    public static final String DEFAULT_MODEL = "stepaudio-2.5-asr-stream";
    /** 逐步废弃的旧流式模型:delta 是增量而不是累计全文。 */
    static final String INCREMENTAL_MODEL = "step-asr-1.1-stream";

    /** 发完 commit 后等 completed 的上限:等不到就用手上已有的收尾,别让按钮卡在"转写中"。 */
    private static final int FINAL_WAIT_SEC = 10;

    private static final HttpClient CLIENT = HttpClient.newBuilder()
            // 明文 http 下 JDK 默认发 h2c 升级头,自建服务端(Uvicorn 等)刷警告;钉死 1.1。
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    private final String url;
    private final String apiKey;
    private final String model;

    public StepFunRealtimeStt(String baseUrl, String apiKey, String model) {
        this.url = baseUrl == null || baseUrl.isBlank() ? DEFAULT_URL : baseUrl.strip();
        this.apiKey = apiKey == null ? "" : apiKey.strip();
        this.model = model == null || model.isBlank() ? DEFAULT_MODEL : model.strip();
    }

    /** 开场的 {@code session.update}:音频格式从 {@link SttAudio#FORMAT} 取;不发 language 交给服务端自检。 */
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
    record Event(String type, String text, String transcript, String error) {}

    /** 读一条服务端事件。读不懂当作没这条,不把一次正常录音判死;错误另有 error 字段。 */
    static Event readEvent(String json) {
        try {
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            String type = string(root, "type");
            if (type == null) {
                return new Event("", null, null, null);
            }
            switch (type) {
                case "error" -> {
                    JsonObject err = root.has("error") && root.get("error").isJsonObject()
                            ? root.getAsJsonObject("error") : new JsonObject();
                    String code = string(err, "code");
                    String message = string(err, "message");
                    String detail = (code == null || code.isBlank() ? "?" : code)
                            + (message == null || message.isBlank() ? "" : ": " + message);
                    return new Event(type, null, null, detail);
                }
                case "conversation.item.input_audio_transcription.delta" -> {
                    return new Event(type, string(root, "text"), null, null);
                }
                case "conversation.item.input_audio_transcription.completed" -> {
                    return new Event(type, null, string(root, "transcript"), null);
                }
                default -> {
                    return new Event(type, null, null, null);
                }
            }
        } catch (RuntimeException e) {
            return new Event("", null, null, null);
        }
    }

    private static String string(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : null;
    }

    /**
     * 把服务端事件翻成 {@link SttListener} 的回调(可单测,不碰网络)。
     *
     * <p>{@code completed} 的 transcript 是权威结果;它缺字段必须报错,不能悄悄变成空转写。
     * 心跳/会话/缓冲区事件与文本无关,忽略。
     */
    static final class Transcript {
        interface Sink {
            void partial(String text);

            void done(String text);

            void error(VoiceError error);
        }

        private final Sink sink;
        private final boolean incremental;
        private volatile String text = "";

        Transcript(String model, Sink sink) {
            this.incremental = INCREMENTAL_MODEL.equals(model);
            this.sink = sink;
        }

        /** 最近一次显示出来的文本;等 completed 超时时拿它收尾。 */
        String text() {
            return text;
        }

        void accept(String json) {
            Event event = readEvent(json);
            if (event.type().isEmpty()) {
                return;
            }
            if (event.error() != null) {
                sink.error(VoiceError.of(VoiceError.API, SERVICE, event.error()));
                return;
            }
            switch (event.type()) {
                case "conversation.item.input_audio_transcription.delta" -> {
                    String piece = event.text();
                    if (piece == null || piece.isEmpty()) {
                        return;
                    }
                    text = incremental ? text + piece : piece;
                    sink.partial(text);
                }
                case "conversation.item.input_audio_transcription.completed" -> {
                    if (event.transcript() == null) {
                        sink.error(VoiceError.of(VoiceError.REPLY_MISSING, SERVICE, "transcript"));
                    } else {
                        sink.done(event.transcript());
                    }
                }
                default -> { /* 会话与缓冲区事件:与文本无关 */ }
            }
        }
    }

    @Override
    public SttSession open(SttListener listener) {
        return new RealtimeSession(listener);
    }

    @Override
    public String describe() {
        return "stepfun-realtime-asr(" + url + ", model=" + model + ")";
    }

    /**
     * 一次流式会话。
     *
     * <p>所有发送挂在同一条 {@code chain} 上依次触发:链头是连接本身,{@code session.update}
     * 紧跟其后,握手期间喂进来的 PCM 自然排队等着;JDK 的 WebSocket 也不允许上一次 send
     * 未完成就发下一帧,这条链顺带把这个约束满足了。{@code finish} 发送 commit 后等
     * completed,超时拿已有文本收尾。
     */
    private final class RealtimeSession implements SttSession {

        private final SttListener listener;
        private final AtomicBoolean settled = new AtomicBoolean();
        private final StringBuilder fragments = new StringBuilder();
        private final Transcript transcript;
        private CompletableFuture<WebSocket> chain;

        RealtimeSession(SttListener listener) {
            this.listener = listener;
            this.transcript = new Transcript(model, new Transcript.Sink() {
                @Override public void partial(String text) {
                    if (!settled.get()) listener.onPartial(text);
                }

                @Override public void done(String text) {
                    settle(text);
                }

                @Override public void error(VoiceError error) {
                    fail(error);
                }
            });
            chain = connect();
            watch(chain);
        }

        private CompletableFuture<WebSocket> connect() {
            if (apiKey.isBlank()) {
                return CompletableFuture.failedFuture(VoiceError.of(VoiceError.NO_KEY, SERVICE));
            }
            return CLIENT.newWebSocketBuilder()
                    .header("Authorization", "Bearer " + apiKey)
                    .connectTimeout(Duration.ofSeconds(10))
                    .buildAsync(URI.create(url), new Events())
                    .thenCompose(ws -> sendText(ws, sessionUpdate(UUID.randomUUID().toString(), model)));
        }

        private CompletableFuture<WebSocket> sendText(WebSocket ws, String frame) {
            return ws.sendText(frame, true).thenApply(sent -> ws);
        }

        @Override
        public synchronized void feed(byte[] pcm) {
            if (settled.get()) {
                return;
            }
            String frame = appendAudio(UUID.randomUUID().toString(), pcm);
            chain = chain.thenCompose(ws -> sendText(ws, frame));
            watch(chain);
        }

        @Override
        public synchronized void finish() {
            if (settled.get()) {
                return;
            }
            String frame = commit(UUID.randomUUID().toString());
            chain = chain.thenCompose(ws -> sendText(ws, frame));
            watch(chain);
            CompletableFuture.runAsync(() -> settle(transcript.text()),
                    CompletableFuture.delayedExecutor(FINAL_WAIT_SEC, TimeUnit.SECONDS));
        }

        @Override
        public synchronized void cancel() {
            settled.set(true);
            chain.thenAccept(WebSocket::abort);
        }

        /** 链上任何一环断了都报一次错;{@code settled} 保证只报第一次。 */
        private void watch(CompletableFuture<WebSocket> link) {
            link.whenComplete((ws, error) -> {
                if (error != null) {
                    fail(error);
                }
            });
        }

        private void fail(Throwable error) {
            if (settled.compareAndSet(false, true)) {
                // 握手失败(key/模型不对)也走这里,不打就只剩界面上一闪而过的一句
                Constants.LOG.warn("[numen-stt] StepFun recognition failed model={}", model, error);
                listener.onError(error);
            }
        }

        private void settle(String result) {
            if (settled.compareAndSet(false, true)) {
                listener.onFinal(result == null ? "" : result);
            }
        }

        /** 收事件。一条消息可能分几次到,{@code last} 为真才算完整一条。 */
        private final class Events implements WebSocket.Listener {

            @Override
            public void onOpen(WebSocket ws) {
                ws.request(1);
            }

            @Override
            public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
                fragments.append(data);
                if (last) {
                    String whole = fragments.toString();
                    fragments.setLength(0);
                    transcript.accept(whole);
                }
                ws.request(1);
                return null;
            }

            @Override
            public CompletionStage<?> onClose(WebSocket ws, int status, String reason) {
                // 已经收过 completed 的话 settled 为真,这里就是正常收尾;否则算断线失败,
                // 不把半截转写当成功。
                fail(VoiceError.closed(status, reason));
                return null;
            }

            @Override
            public void onError(WebSocket ws, Throwable error) {
                fail(error);
            }
        }
    }
}
