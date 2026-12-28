package com.dwinovo.numen.api.client.voice;

import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;

/**
 * 一句话一次 HTTP 请求的合成服务。一家只写自己的协议——请求长什么样、从回应里怎么取音频;发送、超时、报错都在这一处。
 */
interface HttpTts extends TtsBackend {

    /** 界面与报错里说的服务名(商标,不翻译)。 */
    String service();

    /**
     * 把一句话做成一次请求(超时由这里定)。缺 key、缺音色、地址不成样子,直接抛
     * {@link VoiceError}。
     */
    HttpRequest.Builder request(String text);

    /** 从成功的回应里取 WAV;回应本身就是 WAV 的不用写。读不懂一律抛 {@link VoiceError}。 */
    default byte[] wav(byte[] reply) {
        return reply;
    }

    @Override
    default CompletableFuture<byte[]> synthesize(String text) {
        HttpRequest request;
        try {
            request = request(text).timeout(VoiceHttp.REQUEST_TIMEOUT).build();
        } catch (RuntimeException e) {
            // 坏配置只能走异步失败通道:同步抛会把调用线程(渲染线程、管线)带走
            return CompletableFuture.failedFuture(e);
        }
        return VoiceHttp.CLIENT.sendAsync(request, HttpResponse.BodyHandlers.ofByteArray())
                .thenApply(response -> {
                    if (response.statusCode() / 100 != 2) {
                        throw VoiceHttp.httpError(service(), response.statusCode(),
                                new String(response.body(), StandardCharsets.UTF_8));
                    }
                    return wav(response.body());
                });
    }
}
