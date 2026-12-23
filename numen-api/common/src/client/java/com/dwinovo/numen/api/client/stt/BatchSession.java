package com.dwinovo.numen.api.client.stt;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.client.voice.VoiceHttp;

import java.io.ByteArrayOutputStream;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** 整段上传的一次会话:攒 PCM,松手时发一次请求,报一次定稿或错误。每家的协议见 {@link BatchStt}。 */
final class BatchSession implements SttSession {

    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(60);

    private final BatchStt backend;
    private final SttListener listener;
    private final ByteArrayOutputStream pcm = new ByteArrayOutputStream();
    private volatile boolean cancelled;

    BatchSession(BatchStt backend, SttListener listener) {
        this.backend = backend;
        this.listener = listener;
    }

    @Override
    public void feed(byte[] chunk) {
        if (!cancelled) {
            pcm.write(chunk, 0, chunk.length);
        }
    }

    @Override
    public void cancel() {
        cancelled = true;
    }

    @Override
    public void finish() {
        if (cancelled) {
            return;
        }
        HttpRequest request;
        try {
            request = backend.request(pcm.toByteArray()).timeout(REQUEST_TIMEOUT).build();
        } catch (Exception e) {   // 地址填得不成样子之类:和请求失败走同一个出口
            fail(e);
            return;
        }
        VoiceHttp.CLIENT.sendAsync(request, HttpResponse.BodyHandlers.ofLines())
                .thenApply(this::read)
                .whenComplete((text, error) -> {
                    if (error != null) {
                        fail(error);
                    } else if (!cancelled) {
                        listener.onFinal(text);
                    }
                });
    }

    private String read(HttpResponse<Stream<String>> response) {
        try (Stream<String> lines = response.body()) {
            if (response.statusCode() / 100 != 2) {
                throw VoiceHttp.httpError(backend.service(), response.statusCode(),
                        lines.collect(Collectors.joining("\n")));
            }
            return backend.transcript(lines);
        }
    }

    private void fail(Throwable error) {
        if (!cancelled) {
            Constants.LOG.warn("[numen-stt] recognition failed: {}", backend.describe(), error);
            listener.onError(error);
        }
    }
}
