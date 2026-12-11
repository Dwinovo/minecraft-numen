package com.dwinovo.numen.mcp.client.auth;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;

/**
 * 授权服务器元数据(RFC 8414),只取我们用到的字段。
 *
 * @param registrationEndpoint        动态注册端点;没有是 null
 * @param codeChallengeMethods        {@code code_challenge_methods_supported};没写是空
 * @param issuerInResponses           {@code authorization_response_iss_parameter_supported}(RFC 9207)
 * @param clientIdMetadataDocuments   {@code client_id_metadata_document_supported}
 */
record AuthorizationServer(String issuer, String authorizationEndpoint, String tokenEndpoint,
                           String registrationEndpoint, List<String> codeChallengeMethods,
                           boolean issuerInResponses, boolean clientIdMetadataDocuments) {

    /** issuer、authorization_endpoint、token_endpoint 缺了就是格式不对。 */
    static AuthorizationServer parse(JsonObject json) throws OAuthException {
        List<String> methods = new ArrayList<>();
        if (json.has("code_challenge_methods_supported") && json.get("code_challenge_methods_supported").isJsonArray()) {
            for (JsonElement method : json.getAsJsonArray("code_challenge_methods_supported")) {
                if (method.isJsonPrimitive()) {
                    methods.add(method.getAsString());
                }
            }
        }
        return new AuthorizationServer(required(json, "issuer"), required(json, "authorization_endpoint"),
                required(json, "token_endpoint"), optional(json, "registration_endpoint"), List.copyOf(methods),
                flag(json, "authorization_response_iss_parameter_supported"),
                flag(json, "client_id_metadata_document_supported"));
    }

    private static String required(JsonObject json, String name) throws OAuthException {
        String value = optional(json, name);
        if (value == null) {
            throw new OAuthException("the authorization server metadata has no \"" + name + "\"");
        }
        return value;
    }

    private static String optional(JsonObject json, String name) {
        return json.has(name) && json.get(name).isJsonPrimitive() ? json.get(name).getAsString() : null;
    }

    private static boolean flag(JsonObject json, String name) {
        return json.has(name) && json.get(name).isJsonPrimitive() && json.get(name).getAsJsonPrimitive().isBoolean()
                && json.get(name).getAsBoolean();
    }
}
