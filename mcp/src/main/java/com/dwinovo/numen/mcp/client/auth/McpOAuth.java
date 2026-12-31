package com.dwinovo.numen.mcp.client.auth;

import com.dwinovo.numen.oauth.BrowserAuthorization;
import com.dwinovo.numen.oauth.CredentialStore;
import com.dwinovo.numen.oauth.TokenResponse;
import com.dwinovo.numen.mcp.client.McpServerSpec;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * 接入要登录的 MCP 服务器(OAuth 2.1,MCP 2025-11-25 授权规范)。浏览器授权用 {@link BrowserAuthorization},MCP 特有的几步在这里与同包的几个类里:
 * <ol>
 *   <li>资源元数据发现({@link Discovery}):401 的 {@code resource_metadata},没有就按规范探 well-known;</li>
 *   <li>客户端注册按规范的优先顺序({@link ClientRegistration});</li>
 *   <li>授权请求带 PKCE(S256)、{@code state} 与 {@code resource}(RFC 8707);回调带 {@code iss} 的与授权服务器的 issuer 对一遍
 *       (RFC 9207),对不上就拒绝;</li>
 *   <li>运行中 403 {@code insufficient_scope}:把已有的和缺的权限并在一起重新授权;</li>
 *   <li>令牌记着是哪个授权服务器(issuer)发的、给哪个资源的:服务器换了授权服务器,旧令牌作废,重新注册重新登录。</li>
 * </ol>
 *
 * <p>回调方式:一个临时的 {@code 127.0.0.1} 回调端点把收到的每个请求交给 {@link #complete};浏览器和游戏在同一台机器时这就够了。
 * 专用服务器上主人的浏览器落在<i>他自己的</i>回环地址,重定向打不开,主人把地址栏里的网址贴回来({@link #complete})。同一个机制,
 * 两种送网址的办法;进程自己从不需要浏览器。
 *
 * <p>令牌存在宿主给的 {@link CredentialStore}(游戏里是钥匙串),永不进日志。线程:阻塞的方法(授权、刷新)只在后台连接线程上调。
 */
public final class McpOAuth {

    private static final Logger LOG = LoggerFactory.getLogger("Numen");
    /** 授权时等人最久多久。 */
    public static final long AUTH_TIMEOUT_MS = BrowserAuthorization.TIMEOUT_MS;
    /** 离过期不到这么久就先刷新。 */
    private static final long REFRESH_MARGIN_MS = 60_000;
    /** 钥匙串里存这台服务器令牌的"服务名":文件名安全,和模型服务的 key 同住一本。 */
    private static final String KEY_PREFIX = "mcp-oauth.";

    private static final BrowserAuthorization AUTH = new BrowserAuthorization();

    /** 一个服务器存下的令牌。 */
    private record Stored(String accessToken, String refreshToken, long expiresAt, String tokenEndpoint, String issuer,
                          String clientId, String resource, List<String> scope) {}

    private final CredentialStore store;
    private final LongSupplier clock;
    private final Gson gson = new Gson();
    /** 已经为哪些(服务器、权限)升级过授权,同样的不再试:服务器照旧说权限不够就是真不够。 */
    private final Set<String> steppedUp = ConcurrentHashMap.newKeySet();

    public McpOAuth(CredentialStore store, LongSupplier clock) {
        this.store = store;
        this.clock = clock;
    }

    /** 这台服务器的令牌在钥匙串里叫什么。 */
    public static String keyOf(String serverName) {
        return KEY_PREFIX + serverName;
    }

    // ---- 给请求用的令牌 ----

    /** 这台服务器现在该带的 Bearer 令牌(不联网);没存过是 null。 */
    public String bearer(McpServerSpec spec) {
        Stored s = load(spec);
        return s == null ? null : s.accessToken();
    }

    /**
     * 令牌快过期就刷新(联网,阻塞)。
     *
     * @return 刷新后手里有可用的令牌:没存过令牌、或刷新不了(没有刷新令牌、被拒)是 false
     */
    public boolean refreshIfDue(McpServerSpec spec) {
        Stored s = load(spec);
        if (s == null) {
            return false;
        }
        if (clock.getAsLong() < s.expiresAt() - REFRESH_MARGIN_MS) {
            return true;
        }
        return refresh(spec, s);
    }

    private boolean refresh(McpServerSpec spec, Stored s) {
        if (s.refreshToken() == null) {
            return false;
        }
        try {
            TokenResponse tokens = TokenResponse.refresh(s.tokenEndpoint(), s.refreshToken(), s.clientId(), s.resource());
            save(spec, tokens, s.tokenEndpoint(), s.issuer(), s.clientId(), s.resource(), s.scope(), s.refreshToken());
            return true;
        } catch (Exception failed) {
            LOG.warn("[numen-mcp-oauth] '{}' token refresh failed: {}", spec.name(), failed.toString());
            return false;
        }
    }

    /** 忘掉这台服务器的登录(条目删了、或主人要重新登录)。 */
    public void forget(McpServerSpec spec) {
        store.remove(keyOf(spec.name()));
    }

    // ---- 请求被拒时的补救(传输的授权补救调它) ----

    /**
     * 请求被 401/403 拒了:能补救就补救,返回要不要重发。
     * 401:有刷新令牌先刷新;不行就走完整的授权。403 {@code insufficient_scope}:并上缺的权限重新授权(同样的只试一次);
     * 别的 403 补救不了。
     *
     * @param urlSink 授权要打开的网址交给谁
     */
    public boolean onAuthorizationError(McpServerSpec spec, int status, List<String> wwwAuthenticate,
                                        Consumer<String> urlSink) throws Exception {
        Challenge challenge = Challenge.parse(wwwAuthenticate);
        if (status == 403) {
            if (!challenge.insufficientScope()
                    || !steppedUp.add(spec.name() + " " + String.join(" ", challenge.scope()))) {
                return false;
            }
        } else if (status == 401) {
            Stored s = load(spec);
            if (s != null && refresh(spec, s)) {
                return true;
            }
        } else {
            return false;
        }
        authorize(spec, challenge, urlSink);
        return true;
    }

    // ---- 授权 ----

    /**
     * 走完整的授权并存下令牌。阻塞到回调网址送到({@link #complete})或 {@value #AUTH_TIMEOUT_MS} 毫秒。
     *
     * @param urlSink 拿到浏览器要打开的授权网址
     */
    public void authorize(McpServerSpec spec, Challenge challenge, Consumer<String> urlSink) throws Exception {
        Discovery.Resource resource = Discovery.resource(spec.url(), challenge.resourceMetadata());
        AuthorizationServer as = Discovery.authorizationServer(resource.issuer());
        if (!as.codeChallengeMethods().contains("S256")) {
            throw new IllegalStateException("the authorization server does not support PKCE (S256): MCP requires it");
        }
        Stored previous = load(spec);
        boolean sameServer = previous != null && previous.issuer().equals(as.issuer());
        if (previous != null && !sameServer) {
            forget(spec);   // 换了授权服务器:旧令牌不是它发的,作废
        }
        List<String> scopes = !challenge.scope().isEmpty() ? challenge.scope() : resource.scopesSupported();
        if (challenge.insufficientScope() && sameServer) {
            scopes = Challenge.merge(previous.scope(), challenge.scope());   // 已有的加缺的,不丢原来的
        }

        var server = new BrowserAuthorization.Server(as.issuer(), as.authorizationEndpoint(), as.tokenEndpoint(),
                as.issuerInResponses());
        var grant = AUTH.authorize(server, redirect -> ClientRegistration.choose(spec, as, redirect),
                resource.uri(), scopes, urlSink);
        save(spec, grant.tokens(), as.tokenEndpoint(), as.issuer(), grant.clientId(), resource.uri(), scopes, null);
        LOG.info("[numen-mcp-oauth] '{}' authorized", spec.name());
    }

    public static void cancelAll() {
        AUTH.cancelAll();
    }

    public static String complete(String callbackUrl) {
        return AUTH.complete(callbackUrl);
    }

    // ---- 令牌存取 ----

    private void save(McpServerSpec spec, TokenResponse tokens, String tokenEndpoint, String issuer, String clientId,
                      String resource, List<String> scope, String previousRefresh) {
        long lifetime = tokens.expiresIn();
        String refresh = tokens.refreshToken() != null ? tokens.refreshToken() : previousRefresh;
        Stored stored = new Stored(tokens.accessToken(), refresh,
                clock.getAsLong() + (lifetime > 0 ? lifetime : 3600) * 1000, tokenEndpoint, issuer, clientId, resource,
                scope);
        JsonObject o = new JsonObject();
        o.addProperty("access_token", stored.accessToken());
        if (stored.refreshToken() != null) o.addProperty("refresh_token", stored.refreshToken());
        o.addProperty("expires_at", stored.expiresAt());
        o.addProperty("token_endpoint", stored.tokenEndpoint());
        o.addProperty("issuer", stored.issuer());
        o.addProperty("client_id", stored.clientId());
        o.addProperty("resource", stored.resource());
        JsonArray scopes = new JsonArray();
        stored.scope().forEach(scopes::add);
        o.add("scope", scopes);
        store.put(keyOf(spec.name()), o.toString());
    }

    private Stored load(McpServerSpec spec) {
        String text = store.get(keyOf(spec.name()));
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            JsonObject o = gson.fromJson(text, JsonObject.class);
            List<String> scope = new ArrayList<>();
            if (o.has("scope") && o.get("scope").isJsonArray()) {
                o.getAsJsonArray("scope").forEach(e -> scope.add(e.getAsString()));
            }
            return new Stored(o.get("access_token").getAsString(),
                    o.has("refresh_token") ? o.get("refresh_token").getAsString() : null,
                    o.get("expires_at").getAsLong(), o.get("token_endpoint").getAsString(),
                    o.get("issuer").getAsString(), o.get("client_id").getAsString(), o.get("resource").getAsString(),
                    List.copyOf(scope));
        } catch (RuntimeException unreadable) {
            LOG.warn("[numen-mcp-oauth] unreadable credentials for '{}': {}", spec.name(), unreadable.toString());
            return null;
        }
    }
}
