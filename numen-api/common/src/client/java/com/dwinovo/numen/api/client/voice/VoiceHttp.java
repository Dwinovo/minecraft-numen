package com.dwinovo.numen.api.client.voice;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;

/**
 * 语音管线共用的 {@link HttpClient}，以及各后端共用的 URL 卫生工具。TTS 请求不复用
 * LLM 的 {@code HttpLlmTransport}（那边带 SSE 看门狗与重试语义,对二进制响应不适用），
 * 但同样只用 JDK 内置 HttpClient,零第三方依赖。
 */
final class VoiceHttp {

    /** 单句合成的整体超时——TTS 一句话正常几百毫秒到几秒,30s 已经极限。 */
    static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);

    static final HttpClient CLIENT = HttpClient.newBuilder()
            // 明文 http 下 JDK 默认发 h2c 升级头,自建服务端(Uvicorn 等)刷警告;钉死 1.1。
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    /**
     * 用户填的 base URL 缺 scheme 时补上:本机/内网地址补 {@code http}（本地 TTS
     * 服务基本不走 TLS），其余补 {@code https}。空串原样返回,由 {@link #uriOf}
     * 给出人话报错。裸域名曾让 {@code HttpRequest.uri()} 在渲染线程抛
     * "URI with undefined scheme" 直接把游戏崩掉。
     */
    static String ensureScheme(String base) {
        String b = base == null ? "" : base.strip();
        if (b.isEmpty() || b.contains("://")) return b;
        String host = b.split("[/:]", 2)[0];
        boolean local = host.equals("localhost") || host.startsWith("127.")
                || host.startsWith("192.168.") || host.startsWith("10.");
        return (local ? "http://" : "https://") + b;
    }

    /**
     * 拼好的请求 URL → {@link URI}。空/无 host 时抛 {@link VoiceError}
     * ——各后端的 {@code synthesize} 把它接成 failedFuture 走统一的失败通道
     * （表单红字/语音跳过），绝不允许同步炸出去。
     */
    static URI uriOf(String url) {
        String u = url == null ? "" : url.strip();
        if (u.isEmpty() || u.startsWith("/")) {
            throw VoiceError.of(VoiceError.NO_URL);
        }
        URI uri = URI.create(u);
        if (uri.getHost() == null || uri.getScheme() == null) {
            throw VoiceError.of(VoiceError.BAD_URL, u);
        }
        return uri;
    }

    /**
     * HTTP 错误 → {@link VoiceError#HTTP}:响应是 JSON 时挖出厂家的原话(如 Fish 402 的 "Insufficient API credit…")——
     * 顶层的 {@code message}/{@code msg}/{@code detail}/{@code error_msg},或者包在 {@code error}、{@code header}
     * 里的同名字段(豆包 401/403 是 {@code {"header":{"code":…,"message":…}}}),{@code error} 本身是一句话也算;
     * 挖不到才退回截断的原文——界面放不下一坨 JSON。
     */
    static VoiceError httpError(String service, int status, String body) {
        return VoiceError.http(service, status, extractMessage(body));
    }

    private static String extractMessage(String body) {
        String raw = body == null ? "" : body.strip();
        try {
            var el = com.google.gson.JsonParser.parseString(raw);
            if (el.isJsonObject()) {
                var o = el.getAsJsonObject();
                String said = messageIn(o);
                if (said != null) {
                    return said;
                }
                for (String wrapper : MESSAGE_WRAPPERS) {
                    var inner = o.get(wrapper);
                    if (inner != null && inner.isJsonObject()) {
                        said = messageIn(inner.getAsJsonObject());
                        if (said != null) {
                            return said;
                        }
                    }
                }
                var err = o.get("error");
                if (err != null && err.isJsonPrimitive()) {
                    return err.getAsString();
                }
            }
        } catch (RuntimeException ignored) {
            // 不是 JSON——用原文
        }
        return raw.length() > 300 ? raw.substring(0, 300) + "..." : raw;
    }

    /** 厂家把那句原话放在哪个字段,各家叫法不同。 */
    private static final String[] MESSAGE_KEYS = {"message", "msg", "detail", "error_msg"};
    /** 有的厂家把它再包一层。 */
    private static final String[] MESSAGE_WRAPPERS = {"error", "header"};

    private static String messageIn(com.google.gson.JsonObject o) {
        for (String k : MESSAGE_KEYS) {
            if (o.has(k) && o.get(k).isJsonPrimitive()) {
                return o.get(k).getAsString();
            }
        }
        return null;
    }

    private VoiceHttp() {}
}
