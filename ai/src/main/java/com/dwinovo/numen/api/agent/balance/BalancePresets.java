package com.dwinovo.numen.api.agent.balance;

import com.google.gson.JsonObject;

import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 内置的余额查询预设。识别只按 Base URL 的 host（不按厂家 id）：玩家把地址填到别处时，
 * 不能把 key 按厂家 id 猜着发过去。host 按标签边界匹配，{@code api.deepseek.com.evil} 不算。
 *
 * <p>端点用 {@code {{origin}}} 拼，保留玩家填的域名（硅基流动国内/国际站、智谱/Z.ai、88 类中转）；
 * 换站时只改 host 不改路径。
 */
public final class BalancePresets {

    private BalancePresets() {}

    /**
     * 一个预设。
     *
     * @param id    写进档案 {@code preset} 的值，也是界面下拉的标识
     * @param label 给人看的名字（厂家专名，不翻译）
     * @param hosts 认这个预设的 host；空 = 只能手动选（通用模板）
     * @param spec  预设内容
     */
    public record Preset(String id, String label, List<String> hosts, BalanceSpec spec) {}

    private static final List<Preset> ALL = List.of(
            preset("deepseek", "DeepSeek", List.of("api.deepseek.com"),
                    bearer("{{origin}}/user/balance", "balance_infos", "total_balance",
                            null, null, null, "currency", 1)),
            preset("stepfun", "StepFun", List.of("api.stepfun.com", "api.stepfun.ai"),
                    bearer("{{origin}}/v1/accounts", null, "balance",
                            null, null, "CNY", null, 1)),
            preset("siliconflow-cn", "SiliconFlow (CN)", List.of("api.siliconflow.cn"),
                    bearer("{{origin}}/v1/user/info", null, "data.totalBalance",
                            null, null, "CNY", null, 1)),
            preset("siliconflow", "SiliconFlow", List.of("api.siliconflow.com"),
                    bearer("{{origin}}/v1/user/info", null, "data.totalBalance",
                            null, null, "USD", null, 1)),
            preset("openrouter", "OpenRouter", List.of("openrouter.ai"),
                    bearer("{{origin}}/api/v1/credits", null, null,
                            "data.total_usage", "data.total_credits", "USD", null, 1)),
            preset("novita", "Novita AI", List.of("api.novita.ai"),
                    bearer("{{origin}}/v3/user/balance", null, "availableBalance",
                            null, null, "USD", null, 0.0001)),
            preset("xiaomi", "Xiaomi MiMo", List.of("api.xiaomimimo.com"),
                    bearer("{{origin}}/v1/platform/balance", "balance_infos", null,
                            "frozen_balance", "total_available", null, "currency", 1)),
            zhipu("zhipuai", "Zhipu AI", "open.bigmodel.cn", "CNY"),
            zhipu("zai", "Z.AI", "api.z.ai", "USD"),
            // 通用模板不参与自动识别：地址五花八门，玩家自己选、自己改。
            new Preset("general", "General", List.of(),
                    bearer("{{baseUrl}}/user/balance", null, "balance",
                            null, null, "USD", null, 1)));

    public static List<Preset> all() {
        return ALL;
    }

    public static Preset byId(String id) {
        if (id == null) {
            return null;
        }
        for (Preset p : ALL) {
            if (p.id().equals(id)) {
                return p;
            }
        }
        return null;
    }

    /** 按 host 认预设；没有给 {@code null}。 */
    public static Preset detect(String host) {
        String h = host == null ? "" : host.strip().toLowerCase(Locale.ROOT);
        if (h.isEmpty()) {
            return null;
        }
        for (Preset p : ALL) {
            for (String pattern : p.hosts()) {
                if (hostMatches(h, pattern)) {
                    return p;
                }
            }
        }
        return null;
    }

    /** 从 Base URL 取 host（去掉 scheme、路径、端口、userinfo）；取不到是空串。 */
    public static String hostOf(String baseUrl) {
        String raw = baseUrl == null ? "" : baseUrl.strip();
        if (raw.isEmpty()) {
            return "";
        }
        try {
            URI uri = URI.create(raw.contains("://") ? raw : "https://" + raw);
            String host = uri.getHost();
            if (host != null && !host.isBlank()) {
                return host.toLowerCase(Locale.ROOT);
            }
        } catch (RuntimeException notAUrl) {
            // 落到手工解析
        }
        String rest = raw;
        int scheme = rest.indexOf("://");
        if (scheme >= 0) {
            rest = rest.substring(scheme + 3);
        }
        int at = rest.lastIndexOf('@');
        if (at >= 0) {
            rest = rest.substring(at + 1);
        }
        int slash = rest.indexOf('/');
        if (slash >= 0) {
            rest = rest.substring(0, slash);
        }
        int colon = rest.lastIndexOf(':');
        if (colon > 0 && rest.indexOf(']') < colon) {
            rest = rest.substring(0, colon);
        }
        return rest.toLowerCase(Locale.ROOT);
    }

    private static boolean hostMatches(String host, String pattern) {
        return host.equals(pattern) || host.endsWith("." + pattern);
    }

    private static Preset preset(String id, String label, List<String> hosts, BalanceSpec spec) {
        return new Preset(id, label, hosts, spec);
    }

    private static Preset zhipu(String id, String label, String host, String unit) {
        JsonObject headers = rawAuth();
        BalanceSpec spec = new BalanceSpec(false, id,
                "{{origin}}/api/biz/account/query-customer-account-report", BalanceSpec.GET, headers,
                "", null, "data.availableBalance|data.balance|availableBalance|balance",
                null, null, unit, null, "", 1, "success", "msg|message");
        return new Preset(id, label, List.of(host), spec);
    }

    private static BalanceSpec bearer(String url, String rows, String remaining, String used, String total,
                                      String unit, String unitPath, double scale) {
        return new BalanceSpec(false, null, url, BalanceSpec.GET, bearerAuth(), "",
                rows, remaining, used, total, unit, unitPath, "", scale, "", "");
    }

    private static JsonObject bearerAuth() {
        JsonObject h = new JsonObject();
        h.addProperty("Authorization", "Bearer {{apiKey}}");
        h.addProperty("Accept", "application/json");
        return h;
    }

    private static JsonObject rawAuth() {
        JsonObject h = new JsonObject();
        h.addProperty("Authorization", "{{apiKey}}");
        h.addProperty("Accept", "application/json");
        return h;
    }

    /** host → 预设 id，给单测与界面显示用；没有是 {@code null}。 */
    public static String detectId(String baseUrl) {
        Preset p = detect(hostOf(baseUrl));
        return p == null ? null : p.id();
    }

    /** 预设 id → 显示名；没有是 {@code null}。 */
    public static String labelOf(String id) {
        Preset p = byId(id);
        return p == null ? null : p.label();
    }

    /** 只读的 host → id 表，测试用；生产代码走 {@link #detect}。 */
    public static Map<String, String> hostTable() {
        Map<String, String> out = new java.util.TreeMap<>();
        for (Preset p : ALL) {
            for (String host : p.hosts()) {
                out.put(host, p.id());
            }
        }
        return out;
    }
}
