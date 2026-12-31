package com.dwinovo.numen.mcp.client.auth;

import com.dwinovo.numen.oauth.OAuthException;
import com.dwinovo.numen.oauth.OAuthHttp;
import com.dwinovo.numen.mcp.client.McpServerSpec;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.net.URI;

/**
 * 拿哪个客户端 ID 去登录,照 MCP 授权规范的优先顺序:
 * <ol>
 *   <li>服务器配置里填了 {@code client_id} 就用它;</li>
 *   <li>授权服务器元数据里有 {@code client_id_metadata_document_supported: true},就用客户端 ID 元数据文档:{@link #CLIENT_METADATA_URL}
 *       这个固定的 HTTPS 地址,授权服务器自己去取那份文件(里面的 {@code redirect_uris} 是回环地址,端口按 RFC 8252 可变,
 *       我们照旧用临时端口);</li>
 *   <li>否则授权服务器有 {@code registration_endpoint} 就动态注册(RFC 7591);</li>
 *   <li>都不行就明确告诉主人去配置客户端 ID。</li>
 * </ol>
 */
final class ClientRegistration {

    /** Numen 的客户端 ID 元数据文档:网站上托管的一份固定文件,地址同时就是客户端 ID。 */
    static final String CLIENT_METADATA_URL = "https://numen.dwinovo.cn/oauth/client-metadata.json";

    private ClientRegistration() {}

    static String choose(McpServerSpec spec, AuthorizationServer as, URI redirectUri) throws Exception {
        if (!spec.clientId().isBlank()) {
            return spec.clientId();
        }
        if (as.clientIdMetadataDocuments()) {
            return CLIENT_METADATA_URL;
        }
        if (as.registrationEndpoint() != null) {
            return register(as.registrationEndpoint(), redirectUri);
        }
        throw new IllegalStateException("the authorization server (" + as.issuer() + ") accepts neither a client id "
                + "metadata document nor dynamic registration: set \"client_id\" in this server's config to a client "
                + "you registered with it yourself");
    }

    private static String register(String endpoint, URI redirectUri) throws Exception {
        JsonObject metadata = new JsonObject();
        metadata.addProperty("client_name", "Numen");
        JsonArray redirects = new JsonArray();
        redirects.add(redirectUri.toString());
        metadata.add("redirect_uris", redirects);
        JsonArray grants = new JsonArray();
        grants.add("authorization_code");
        grants.add("refresh_token");
        metadata.add("grant_types", grants);
        JsonArray responses = new JsonArray();
        responses.add("code");
        metadata.add("response_types", responses);
        metadata.addProperty("token_endpoint_auth_method", "none");   // 公开客户端,靠 PKCE
        metadata.addProperty("application_type", "native");
        JsonObject registered;
        try {
            registered = OAuthHttp.postJson(endpoint, metadata);
        } catch (OAuthException refused) {
            throw new IllegalStateException("dynamic client registration was refused: " + refused.getMessage(), refused);
        }
        String clientId = OAuthHttp.string(registered, "client_id");
        if (clientId == null) {
            throw new IllegalStateException("dynamic client registration returned no client_id");
        }
        return clientId;
    }
}
