package com.dwinovo.numen.oauth;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;

/**
 * OAuth 用到的 HTTP 全在这一处:取元数据(GET)、令牌请求(POST 表单)、动态注册(POST JSON),撤销成功可无正文。
 * 非 2xx 一律是 {@link OAuthException}:有 RFC 6749 §5.2 的错误对象就带上它,没有就报 HTTP 状态码。
 */
public final class OAuthHttp {

    private static final HttpClient HTTP = HttpClient.newBuilder()
            // 明文 http 下 JDK 默认发 h2c 升级头,自建服务端(Uvicorn 等)刷警告;钉死 1.1。
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(20)).build();

    private OAuthHttp() {}

    public static JsonObject getJson(String url) throws IOException, InterruptedException, OAuthException {
        return send(request(url).GET().build());
    }

    static JsonObject postForm(String url, Map<String, String> form)
            throws IOException, InterruptedException, OAuthException {
        return send(request(url).header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(FormCodec.encode(form), StandardCharsets.UTF_8)).build());
    }

    public static JsonObject postJson(String url, JsonObject body) throws IOException, InterruptedException, OAuthException {
        return send(request(url).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8)).build());
    }

    /** JSON 对象里的字符串字段(任何基本类型按文本取);没有或不是基本类型是 null。 */
    public static String string(JsonObject json, String name) {
        return json.has(name) && json.get(name).isJsonPrimitive() ? json.get(name).getAsString() : null;
    }

    private static HttpRequest.Builder request(String url) {
        return HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(20)).header("Accept", "application/json");
    }

    private static JsonObject send(HttpRequest request) throws IOException, InterruptedException, OAuthException {
        return send(request, true);
    }

    public static void revoke(String endpoint, String clientId, String refreshToken)
            throws IOException, InterruptedException, OAuthException {
        String form = FormCodec.encode(Map.of("client_id", clientId, "token", refreshToken, "token_type_hint", "refresh_token"));
        send(request(endpoint).header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form)).build(), false);
    }

    private static JsonObject send(HttpRequest request, boolean expectJson)
            throws IOException, InterruptedException, OAuthException {
        HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        int status = response.statusCode();
        JsonObject body = asObject(response.body());
        if (status / 100 != 2) {
            if (body != null && body.has("error") && body.get("error").isJsonPrimitive()) {
                String error = body.get("error").getAsString();
                String description = body.has("error_description") && body.get("error_description").isJsonPrimitive()
                        ? body.get("error_description").getAsString() : null;
                throw new OAuthException(description == null ? error : error + ": " + description, error);
            }
            throw new OAuthException(request.method() + " " + request.uri() + " → HTTP " + status);
        }
        if (expectJson && body == null) {
            throw new OAuthException(request.method() + " " + request.uri() + " → HTTP " + status
                    + " without a JSON object body");
        }
        return body;
    }

    private static JsonObject asObject(String text) {
        try {
            return JsonParser.parseString(text).getAsJsonObject();
        } catch (RuntimeException notAnObject) {
            return null;
        }
    }
}
