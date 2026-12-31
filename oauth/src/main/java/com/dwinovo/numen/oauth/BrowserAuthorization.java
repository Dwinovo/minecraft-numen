package com.dwinovo.numen.oauth;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** 每个使用方持有自己的授权集合。注册、凭据和授权的生命周期由使用方管理。 */
public final class BrowserAuthorization {
    public static final long TIMEOUT_MS = 5 * 60 * 1000;
    private final Map<String, CompletableFuture<Map<String, String>>> pending = new ConcurrentHashMap<>();

    public record Server(String issuer, String authorize, String token, boolean requireIssuer) {}
    public record Grant(String clientId, TokenResponse tokens) {}

    @FunctionalInterface
    public interface Registration {
        String clientId(URI redirect) throws Exception;
    }

    public Grant authorize(Server server, Registration registration, String resource, List<String> scopes,
                           Consumer<String> open) throws Exception {
        String verifier = Pkce.randomValue();
        String state = Pkce.randomValue();
        var answer = new CompletableFuture<Map<String, String>>();
        HttpServer listener = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        listener.createContext("/callback", request -> callback(request, state));
        listener.start();
        pending.put(state, answer);
        try {
            URI redirect = URI.create("http://127.0.0.1:" + listener.getAddress().getPort() + "/callback");
            String clientId = registration.clientId(redirect);
            Map<String, String> query = new LinkedHashMap<>();
            query.put("response_type", "code");
            query.put("client_id", clientId);
            query.put("redirect_uri", redirect.toString());
            query.put("state", state);
            query.put("code_challenge", Pkce.challenge(verifier));
            query.put("code_challenge_method", "S256");
            query.put("resource", resource);
            if (!scopes.isEmpty()) query.put("scope", String.join(" ", scopes));
            open.accept(FormCodec.appendQuery(server.authorize(), query));
            var response = answer.get(TIMEOUT_MS, TimeUnit.MILLISECONDS);
            if (response.containsKey("error")) {
                throw new OAuthException("Authorization denied", response.get("error"));
            }
            String issuer = response.get("iss");
            if ((issuer != null || server.requireIssuer()) && !server.issuer().equals(issuer)) {
                throw new IllegalStateException("Expected issuer " + server.issuer() + ", received " + issuer);
            }
            String code = response.get("code");
            if (code == null || code.isBlank()) throw new OAuthException("Missing authorization code");
            TokenResponse tokens = TokenResponse.request(server.token(),
                    Map.of("grant_type", "authorization_code", "code", code, "redirect_uri", redirect.toString(),
                            "code_verifier", verifier), clientId, resource);
            return new Grant(clientId, tokens);
        } finally {
            pending.remove(state);
            listener.stop(0);
        }
    }

    public void cancelAll() {
        pending.values().forEach(answer -> answer.cancel(false));
    }

    /** 在另一台机器上打开浏览器的使用方也能送回地址栏文字或查询串。 */
    public String complete(String address) {
        var params = parameters(address);
        var answer = pending.get(params.getOrDefault("state", ""));
        return answer != null && answer.complete(params) ? null : "no pending authorization matches this address";
    }

    private static Map<String, String> parameters(String address) {
        if (address == null) return Map.of();
        String url = address.strip().split("#", 2)[0];
        try {
            return FormCodec.decode(url.substring(url.indexOf('?') + 1));
        } catch (IllegalArgumentException malformed) {
            return Map.of();
        }
    }

    private void callback(HttpExchange request, String state) throws IOException {
        URI uri = request.getRequestURI();
        var params = parameters(uri.toString());
        var answer = pending.get(state);
        boolean matched = "GET".equals(request.getRequestMethod()) && "/callback".equals(uri.getRawPath())
                && state.equals(params.get("state")) && answer != null && !answer.isDone();
        // 浏览器收到答复再唤醒等待线程,避免它先把监听器关闭。此时尚未交换令牌。
        try (request) {
            String message = matched ? "Return to Numen. / 请返回游戏。" : "Invalid callback. / 无效的授权回调。";
            byte[] bytes = message.getBytes(StandardCharsets.UTF_8);
            request.getResponseHeaders().set("Cache-Control", "no-store");
            request.getResponseHeaders().set("Content-Type", "text/plain; charset=utf-8");
            request.sendResponseHeaders(matched ? 200 : 400, bytes.length);
            request.getResponseBody().write(bytes);
        } finally {
            if (matched) answer.complete(params);
        }
    }
}
