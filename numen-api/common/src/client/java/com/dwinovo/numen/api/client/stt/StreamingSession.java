package com.dwinovo.numen.api.client.stt;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.client.voice.VoiceError;
import com.dwinovo.numen.api.client.voice.VoiceHttp;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.net.http.WebSocketHandshakeException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 实时识别的一次会话:连上、发开场的帧、边录边发音频、松手发收尾的帧、等服务端的定稿。
 * 每家服务只写自己的协议({@link Protocol});连接、发送的先后、结果只报一次、断线与超时都在这一处。
 *
 * <h2>发送排成一条链</h2>
 * JDK 的 {@link WebSocket} 不允许上一次发送没完成就发下一帧,所以每一帧都挂在同一条 {@code chain} 上依次发出。
 * 链头是连接(要等服务端认可开场的协议,链头是那一声认可),握手期间喂进来的音频自然排在后面等着。
 * 帧在排进链的那一刻由协议生成,排的先后就是发出的先后——帧里带序号的协议,序号跟着发出的次序走。
 *
 * <h2>收场只有两种</h2>
 * 服务端给了定稿({@link Replies#done}),或者出错({@link Replies#fail}、断线、超时)。松手之后等不到定稿就是出错:
 * 边说边出的字可能还会被服务端改掉,不拿它冒充定稿。
 */
final class StreamingSession implements SttSession {

    /** 服务端认可开场之前,音频最多等多久。 */
    private static final int READY_WAIT_SEC = 15;
    /** 松手之后,定稿最多等多久。 */
    private static final int FINAL_WAIT_SEC = 10;

    private static final HttpClient CLIENT = HttpClient.newBuilder()
            // 明文 ws 下 JDK 默认发 h2c 升级头,自建服务端(Uvicorn 等)刷警告;钉死 1.1。
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    /** 一帧:文本帧或二进制帧,二者有且只有一个。 */
    record Frame(String text, byte[] binary) {
        static Frame text(String text) {
            return new Frame(text, null);
        }

        static Frame binary(byte[] binary) {
            return new Frame(null, binary);
        }
    }

    /**
     * 一家实时识别服务的协议。一次会话一个实例,可以带自己的状态(序号、攥着的一块音频、攒下的句子)。
     * {@link #opening}、{@link #audio}、{@link #finish} 在录音线程上按次序调;{@link #receive} 在收消息的线程上按次序调。
     */
    interface Protocol {
        /** 界面与报错里说的服务名。 */
        String service();

        /** 连上之后先发的帧。 */
        List<Frame> opening();

        /** 音频要不要等服务端认可开场({@link Replies#ready})才发。 */
        default boolean awaitsReady() {
            return false;
        }

        /** 一块采到的 PCM 要发的帧;可以一帧不发(先攥着)。 */
        List<Frame> audio(byte[] pcm);

        /** 松手时要发的帧。 */
        List<Frame> finish();

        /** 一条完整的消息到了,文本帧或二进制帧与 {@link Frame} 一一对应。 */
        void receive(Frame message, Replies replies);
    }

    /** 协议读懂一条消息之后告诉会话的事。 */
    interface Replies {
        /** 服务端认可了开场,音频可以发了。 */
        void ready();

        /** 到此刻听到了什么(整段替换输入框里的字)。 */
        void partial(String text);

        /** 定稿。 */
        void done(String text);

        void fail(Throwable error);
    }

    private final String label;
    private final Protocol protocol;
    private final SttListener listener;
    private final AtomicBoolean settled = new AtomicBoolean();
    private final CompletableFuture<WebSocket> opened;
    private final CompletableFuture<WebSocket> ready = new CompletableFuture<>();
    private CompletableFuture<WebSocket> chain;

    /**
     * @param label   日志里的一行描述(哪一家、哪个模型),不含 key
     * @param headers 连接时的请求头(鉴权等)
     */
    StreamingSession(String label, URI url, Map<String, String> headers, Protocol protocol, SttListener listener) {
        this.label = label;
        this.protocol = protocol;
        this.listener = listener;
        List<Frame> opening = protocol.opening();
        WebSocket.Builder builder = CLIENT.newWebSocketBuilder().connectTimeout(Duration.ofSeconds(10));
        headers.forEach(builder::header);
        CompletableFuture<WebSocket> link = builder.buildAsync(url, new Events());
        for (Frame frame : opening) {
            link = link.thenCompose(ws -> send(ws, frame));
        }
        opened = link;
        watch(opened);
        if (protocol.awaitsReady()) {
            ready.orTimeout(READY_WAIT_SEC, TimeUnit.SECONDS);
            chain = ready;
            watch(chain);
        } else {
            chain = opened;
        }
    }

    @Override
    public synchronized void feed(byte[] pcm) {
        if (!settled.get()) {
            enqueue(protocol.audio(pcm));
        }
    }

    @Override
    public synchronized void finish() {
        if (settled.get()) {
            return;
        }
        enqueue(protocol.finish());
        CompletableFuture.runAsync(() -> fail(VoiceError.of(VoiceError.REPLY_MISSING, protocol.service(), "final transcript")),
                CompletableFuture.delayedExecutor(FINAL_WAIT_SEC, TimeUnit.SECONDS));
    }

    @Override
    public synchronized void cancel() {
        settled.set(true);
        opened.thenAccept(WebSocket::abort);
    }

    private void enqueue(List<Frame> frames) {
        for (Frame frame : frames) {
            chain = chain.thenCompose(ws -> send(ws, frame));
        }
        watch(chain);
    }

    private static CompletableFuture<WebSocket> send(WebSocket ws, Frame frame) {
        CompletableFuture<WebSocket> sent = frame.text() != null
                ? ws.sendText(frame.text(), true)
                : ws.sendBinary(ByteBuffer.wrap(frame.binary()), true);
        return sent.thenApply(x -> ws);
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
            // 握手失败(key、模型不对)也走这里,不打就只剩界面上一闪而过的一句
            Constants.LOG.warn("[numen-stt] recognition failed: {}", label, error);
            listener.onError(refused(error));
            opened.thenAccept(WebSocket::abort);
        }
    }

    /** 握手被拒(key 不对、没开通)是一次 HTTP 应答:说出状态码与服务端的原话,别只剩一个异常类名。 */
    private Throwable refused(Throwable error) {
        for (Throwable cur = error; cur != null; cur = cur.getCause() == cur ? null : cur.getCause()) {
            if (cur instanceof WebSocketHandshakeException refused) {
                HttpResponse<?> response = refused.getResponse();
                String said = response.body() instanceof byte[] bytes ? new String(bytes, StandardCharsets.UTF_8)
                        : response.body() == null ? "" : response.body().toString();
                return VoiceHttp.httpError(protocol.service(), response.statusCode(), said);
            }
        }
        return error;
    }

    private void done(String text) {
        if (settled.compareAndSet(false, true)) {
            listener.onFinal(text);
            opened.thenAccept(ws -> ws.sendClose(WebSocket.NORMAL_CLOSURE, ""));
        }
    }

    private final Replies replies = new Replies() {
        @Override public void ready() {
            opened.thenAccept(ready::complete);
        }

        @Override public void partial(String text) {
            if (!settled.get()) {
                listener.onPartial(text);
            }
        }

        @Override public void done(String text) {
            StreamingSession.this.done(text);
        }

        @Override public void fail(Throwable error) {
            StreamingSession.this.fail(error);
        }
    };

    /** 收消息。一条消息可能分几次到,{@code last} 为真才算完整一条。 */
    private final class Events implements WebSocket.Listener {

        private final StringBuilder text = new StringBuilder();
        private final ByteArrayOutputStream binary = new ByteArrayOutputStream();

        @Override
        public void onOpen(WebSocket ws) {
            ws.request(1);
        }

        @Override
        public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
            text.append(data);
            if (last) {
                String whole = text.toString();
                text.setLength(0);
                protocol.receive(Frame.text(whole), replies);
            }
            ws.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onBinary(WebSocket ws, ByteBuffer data, boolean last) {
            byte[] part = new byte[data.remaining()];
            data.get(part);
            binary.writeBytes(part);
            if (last) {
                byte[] whole = binary.toByteArray();
                binary.reset();
                protocol.receive(Frame.binary(whole), replies);
            }
            ws.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket ws, int status, String reason) {
            // 已经收过定稿的话 settled 为真,这里就是正常收尾;否则算断线,不把半截的字当成功
            fail(VoiceError.closed(status, reason));
            return null;
        }

        @Override
        public void onError(WebSocket ws, Throwable error) {
            fail(error);
        }
    }
}
