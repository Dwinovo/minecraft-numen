package com.dwinovo.numen.mcp.client.auth;

import com.google.gson.JsonObject;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 令牌端点的成功回答(RFC 6749 §5.1)。
 *
 * @param refreshToken 没发是 null
 * @param expiresIn    {@code expires_in} 秒;没写是 0
 */
record TokenResponse(String accessToken, String refreshToken, long expiresIn) {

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
        return parse(OAuthHttp.postForm(endpoint, form));
    }

    /** {@code access_token} 与 {@code token_type}(必须是 Bearer,不分大小写)缺了或不对就是格式不对。 */
    static TokenResponse parse(JsonObject json) throws OAuthException {
        String accessToken = string(json, "access_token");
        if (accessToken == null) {
            throw new OAuthException("the token response has no \"access_token\"");
        }
        String type = string(json, "token_type");
        if (type == null || !type.equalsIgnoreCase("Bearer")) {
            throw new OAuthException("the token response's token_type is " + type + ", not Bearer");
        }
        String expires = string(json, "expires_in");
        long expiresIn;
        try {
            expiresIn = expires == null ? 0 : Long.parseLong(expires);
        } catch (NumberFormatException malformed) {
            throw new OAuthException("the token response's expires_in is not a number: " + expires);
        }
        return new TokenResponse(accessToken, string(json, "refresh_token"), expiresIn);
    }

    private static String string(JsonObject json, String name) {
        return json.has(name) && json.get(name).isJsonPrimitive() ? json.get(name).getAsString() : null;
    }
}
