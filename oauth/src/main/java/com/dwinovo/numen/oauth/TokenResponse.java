package com.dwinovo.numen.oauth;

import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 令牌端点的成功回答(RFC 6749 §5.1)。
 *
 * @param refreshToken 没发是 null
 * @param expiresIn    {@code expires_in} 秒;没写是 0
 */
public record TokenResponse(String accessToken, String refreshToken, long expiresIn) {

    public static TokenResponse refresh(String endpoint, String refreshToken, String clientId, String resource)
            throws IOException, InterruptedException, OAuthException {
        return request(endpoint, Map.of("grant_type", "refresh_token", "refresh_token", refreshToken), clientId, resource);
    }

    @Override public String toString() {
        return "TokenResponse[redacted]";
    }

    /**
     * 向令牌端点发一次请求。公开客户端:{@code client_id} 在请求体里,不带密钥。两种 grant 只差 {@code grant} 里的参数。
     *
     * @param grant    {@code grant_type} 与这种 grant 自己的参数
     * @param resource RFC 8707 的资源;没有就不带
     */
    static TokenResponse request(String endpoint, Map<String, String> grant, String clientId, String resource)
            throws IOException, InterruptedException, OAuthException {
        Map<String, String> form = new LinkedHashMap<>(grant);
        form.put("client_id", clientId);
        if (resource != null) {
            form.put("resource", resource);
        }
        JsonObject json;
        try {
            json = OAuthHttp.postForm(endpoint, form);
        } catch (OAuthException refused) {
            throw new OAuthException("token endpoint refused: " + refused.getMessage(), refused.error());
        }
        return parse(json);
    }

    /** {@code access_token} 与 {@code token_type}(必须是 Bearer,不分大小写)缺了或不对就是格式不对。 */
    static TokenResponse parse(JsonObject json) throws OAuthException {
        String accessToken = OAuthHttp.string(json, "access_token");
        if (accessToken == null) {
            throw new OAuthException("the token response has no \"access_token\"");
        }
        String type = OAuthHttp.string(json, "token_type");
        if (type == null || !type.equalsIgnoreCase("Bearer")) {
            throw new OAuthException("the token response's token_type is " + type + ", not Bearer");
        }
        return new TokenResponse(accessToken, OAuthHttp.string(json, "refresh_token"), expiresIn(json));
    }

    /** {@code expires_in}:JSON 数字(整数或 3600.0 这样的)取整,字符串按整数解析;没写是 0,别的是格式不对。 */
    private static long expiresIn(JsonObject json) throws OAuthException {
        if (!json.has("expires_in")) {
            return 0;
        }
        JsonPrimitive value = json.get("expires_in").isJsonPrimitive() ? json.get("expires_in").getAsJsonPrimitive() : null;
        try {
            if (value != null && value.isNumber()) {
                return value.getAsNumber().longValue();
            }
            if (value != null && value.isString()) {
                return Long.parseLong(value.getAsString());
            }
        } catch (NumberFormatException malformed) {
            // 落到下面统一报
        }
        throw new OAuthException("the token response's expires_in is not a number: " + json.get("expires_in"));
    }
}
