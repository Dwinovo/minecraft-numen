package com.dwinovo.numen.api.agent.balance;

import com.dwinovo.numen.api.agent.http.HttpLlmTransport;
import com.dwinovo.numen.api.agent.http.ProviderReply;
import com.dwinovo.numen.api.ai.AiLog;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/**
 * 发一次余额查询并读回余额。只做余额这一种请求，不复用会话的 SSE 传输；但 HTTP 客户端、代理与
 * 超时口径跟调模型一致（{@link HttpLlmTransport#newClient}）。
 *
 * <p>失败一律作为 {@link BalanceResult} 交回，不让 future 异常完成：界面要的是"查不到 + 为什么"，
 * 不是一个要接的异常。日志只记方法与域名，不记 Key，也不记带 Key 的完整 URL。
 */
public final class BalanceQuery {

    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(15);
    private static final int MAX_BODY_CHARS = 2 * 1024 * 1024;
    private static final String USER_AGENT = "numen-companion-mod (github.com/dwinovo)";

    private BalanceQuery() {}

    /**
     * @param spec      生效的查询配置（{@link BalanceSpec#effective} 的结果）
     * @param apiKey    钥匙串里的 key（或表单里正在输入的）
     * @param baseUrl   档案解析出的接口基址
     * @param proxy     档案代理，空 = 直连
     * @param provider  厂家 id，供模板 {@code {{provider}}} 用
     * @param model     型号 id，供模板 {@code {{model}}} 用
     */
    public static CompletableFuture<BalanceResult> query(BalanceSpec spec, String apiKey, String baseUrl,
                                                         String proxy, String provider, String model) {
        if (spec == null) {
            return CompletableFuture.completedFuture(BalanceResult.of(BalanceResult.NO_PRESET));
        }
        String key = apiKey == null ? "" : apiKey.strip();
        if (key.isEmpty()) {
            return CompletableFuture.completedFuture(BalanceResult.of(BalanceResult.NEED_KEY));
        }
        String base = baseUrl == null ? "" : baseUrl.strip();
        if (base.isEmpty() && usesBase(spec.url())) {
            return CompletableFuture.completedFuture(BalanceResult.of(BalanceResult.NEED_URL));
        }

        HttpRequest request;
        try {
            String url = fill(spec.url(), key, base, provider, model);
            URI uri = URI.create(url);
            if (uri.getScheme() == null || uri.getHost() == null) {
                return CompletableFuture.completedFuture(BalanceResult.failed("Invalid balance URL"));
            }
            request = request(spec, key, base, provider, model, uri);
        } catch (RuntimeException badRequest) {
            return CompletableFuture.completedFuture(BalanceResult.failed(
                    redact("Invalid balance request: " + causeText(badRequest), key)));
        }

        HttpClient client = HttpLlmTransport.newClient(proxy);
        String origin = origin(base);
        AiLog.LOG.debug("[numen-balance] {} {} ({})", request.method(), origin, spec.preset());
        return client.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .handle((response, error) -> {
                    if (error != null) {
                        BalanceResult failed = BalanceResult.failed(redact(causeText(unwrap(error)), key));
                        AiLog.LOG.debug("[numen-balance] {} {} -> {} {}", request.method(), origin,
                                failed.state(), failed.error());
                        return failed;
                    }
                    BalanceResult result = parse(spec, response.statusCode(), response.body());
                    if (result.error() != null && !result.error().isBlank()) {
                        result = new BalanceResult(result.state(), result.rows(), redact(result.error(), key));
                    }
                    AiLog.LOG.debug("[numen-balance] {} {} -> {} {}", request.method(), origin,
                            result.state(), result.error() == null ? "" : result.error());
                    return result;
                });
    }

    private static HttpRequest request(BalanceSpec spec, String key, String base, String provider,
                                       String model, URI uri) {
        Map<String, String> headers = new LinkedHashMap<>();
        if (spec.headers() != null) {
            for (Map.Entry<String, JsonElement> e : spec.headers().entrySet()) {
                if (!e.getValue().isJsonPrimitive()) {
                    continue;
                }
                String value = fill(e.getValue().getAsString(), key, base, provider, model);
                if (!value.isBlank()) {
                    headers.put(e.getKey(), value);
                }
            }
        }
        headers.putIfAbsent("Accept", "application/json");
        headers.putIfAbsent("Authorization", "Bearer " + key);
        headers.putIfAbsent("User-Agent", USER_AGENT);

        String payload = fill(spec.body(), key, base, provider, model);
        if (!payload.isBlank()) {
            headers.putIfAbsent("Content-Type", "application/json");
        }

        HttpRequest.Builder b = HttpRequest.newBuilder(uri).timeout(REQUEST_TIMEOUT);
        headers.forEach(b::header);
        String method = spec.method() == null || spec.method().isBlank()
                ? BalanceSpec.GET : spec.method().strip().toUpperCase(Locale.ROOT);
        if (payload.isBlank()) {
            b.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            b.method(method, HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8));
        }
        return b.build();
    }

    private static BalanceResult parse(BalanceSpec spec, int status, String body) {
        String text = body == null ? "" : body;
        if (text.length() > MAX_BODY_CHARS) {
            return BalanceResult.failed("Response is too large");
        }
        if (status < 200 || status >= 300) {
            String said = providerMessage(text);
            if (status == 401 || status == 403) {
                return BalanceResult.auth(said.isBlank() ? "HTTP " + status : said);
            }
            return BalanceResult.failed(said.isBlank() ? "HTTP " + status : "HTTP " + status + ": " + said);
        }
        if (text.isBlank()) {
            return BalanceResult.failed("Empty response");
        }

        JsonElement root;
        try {
            root = JsonParser.parseString(text);
        } catch (RuntimeException notJson) {
            return BalanceResult.failed("Response is not JSON");
        }

        if (spec.success() != null && !spec.success().isBlank()) {
            Boolean ok = JsonPaths.bool(root, spec.success());
            if (Boolean.FALSE.equals(ok)) {
                String said = JsonPaths.text(root, spec.message());
                if (said == null && root.isJsonObject()) {
                    said = ProviderReply.of(root.getAsJsonObject());
                }
                return BalanceResult.failed(said == null || said.isBlank() ? "Query failed" : said);
            }
        }

        JsonElement rowsRoot = spec.rows() == null || spec.rows().isBlank()
                ? root : JsonPaths.get(root, spec.rows());
        if (rowsRoot == null) {
            return BalanceResult.failed("Response is missing " + spec.rows());
        }

        List<JsonElement> items = new ArrayList<>();
        if (rowsRoot.isJsonArray()) {
            rowsRoot.getAsJsonArray().forEach(items::add);
        } else if (rowsRoot.isJsonObject()) {
            items.add(rowsRoot);
        } else {
            return BalanceResult.failed("Unexpected balance response");
        }

        List<BalanceRow> rows = new ArrayList<>();
        int skipped = 0;
        for (JsonElement item : items) {
            Double remaining = JsonPaths.number(item, spec.remaining());
            Double used = JsonPaths.number(item, spec.used());
            Double total = JsonPaths.number(item, spec.total());
            if (remaining == null && total != null && used != null) {
                remaining = total - used;
            }
            if (remaining == null && used == null && total == null) {
                skipped++;
                continue;
            }
            if (spec.scale() != 1) {
                remaining = scale(remaining, spec.scale());
                used = scale(used, spec.scale());
                total = scale(total, spec.scale());
            }
            String unit = JsonPaths.text(item, spec.unitPath());
            if (unit == null || unit.isBlank()) {
                unit = spec.unit();
            }
            String plan = JsonPaths.text(item, spec.plan());
            rows.add(new BalanceRow(remaining, used, total, unit, plan));
        }
        if (rows.isEmpty()) {
            return BalanceResult.failed("No balance amount in response");
        }
        // 同一账号列出多个钱包时，空的（恰好 0）不显示；全都空才留着，让人看见"确实是 0"。
        if (rows.size() > 1 && rows.stream().anyMatch(r -> r.remaining() != null && r.remaining() > 0)) {
            rows.removeIf(r -> r.remaining() != null && r.remaining() == 0);
        }
        return BalanceResult.ok(rows, skipped);
    }

    private static Double scale(Double value, double scale) {
        return value == null ? null : value * scale;
    }

    private static String providerMessage(String body) {
        String text = body == null ? "" : body.strip();
        try {
            JsonElement root = JsonParser.parseString(text);
            if (root.isJsonObject()) {
                JsonObject o = root.getAsJsonObject();
                String said = ProviderReply.of(o);
                if (said != null && !said.isBlank()) {
                    return said.strip();
                }
            }
        } catch (RuntimeException notJson) {
            // 网关的纯文本错误页：原文就是原话
        }
        return text.length() > 300 ? text.substring(0, 300) + "..." : text;
    }

    private static boolean usesBase(String urlTemplate) {
        return urlTemplate != null
                && (urlTemplate.contains("{{baseUrl}}") || urlTemplate.contains("{{origin}}"));
    }

    private static String fill(String template, String key, String base, String provider, String model) {        if (template == null || template.isEmpty()) {
            return "";
        }
        return template
                .replace("{{apiKey}}", key)
                .replace("{{baseUrl}}", trimSlash(base))
                .replace("{{origin}}", origin(base))
                .replace("{{provider}}", provider == null ? "" : provider)
                .replace("{{model}}", model == null ? "" : model);
    }

    private static String trimSlash(String base) {
        String b = base == null ? "" : base.strip();
        while (b.endsWith("/")) {
            b = b.substring(0, b.length() - 1);
        }
        return b;
    }

    /** scheme + authority；路径段（{@code /v1}、{@code /api/v1}）不进来。 */
    private static String origin(String baseUrl) {
        String raw = baseUrl == null ? "" : baseUrl.strip();
        try {
            URI uri = URI.create(raw.contains("://") ? raw : "https://" + raw);
            if (uri.getScheme() != null && uri.getRawAuthority() != null) {
                return uri.getScheme() + "://" + uri.getRawAuthority();
            }
        } catch (RuntimeException notAUrl) {
            // 落到手工解析
        }
        String rest = raw;
        int scheme = rest.indexOf("://");
        if (scheme >= 0) {
            rest = rest.substring(0, scheme + 3) + rest.substring(scheme + 3).split("[/?#]", 2)[0];
        }
        return rest;
    }

    private static Throwable unwrap(Throwable error) {
        Throwable t = error;
        while ((t instanceof CompletionException || t instanceof java.util.concurrent.ExecutionException)
                && t.getCause() != null) {
            t = t.getCause();
        }
        return t;
    }

    private static String causeText(Throwable error) {
        if (error == null) {
            return "unknown error";
        }
        String said = error.getMessage();
        String text = said == null || said.isBlank() ? error.getClass().getSimpleName() : said;
        return text.length() > 300 ? text.substring(0, 300) + "..." : text;
    }

    /** 错误话里可能带着地址或厂家回显的 key，不要把它写进日志或界面。 */
    private static String redact(String text, String key) {
        if (text == null || key == null || key.isBlank()) {
            return text;
        }
        return text.replace(key, "***");
    }
}
