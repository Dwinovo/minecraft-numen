package com.dwinovo.numen.api.agent.balance;

import com.google.gson.JsonObject;

import java.util.Locale;

/**
 * 一份余额查询配置：去哪问、怎么问、从回包里取哪几个数。厂家预设({@link BalancePresets})给一份，
 * 玩家在档案里改过的字段盖在上面；空字段表示"沿用预设"。
 *
 * <p>JSON 里存的都是模板，不存 key：{@code {{apiKey}}} 在发请求那一刻才换成钥匙串里的 key。
 *
 * @param enabled   档案有没有开启余额查询（默认关闭）
 * @param preset    选的是哪个预设；空 = 按 Base URL 的 host 自动识别
 * @param url       请求地址模板，支持 {@code {{baseUrl}}}、{{@code {{origin}}}} 等变量
 * @param method    HTTP 方法，缺省 GET
 * @param headers   请求头，值也是模板
 * @param body      请求体模板；空 = 不带
 * @param rows      回包里余额数组的路径；空 = 整个回包就是一行
 * @param remaining 剩余金额的路径（相对 rows 的一行）；空 = 用 total − used
 * @param used      已用金额的路径
 * @param total     总量/总额的路径
 * @param unit      币种字面量
 * @param unitPath  币种字段路径；有值时优先于 {@link #unit}
 * @param plan      套餐名字段路径
 * @param scale     金额倍率（如 Novita 的 0.0001）
 * @param success   成功标志字段路径；读到 false 按 {@link #message} 报错
 * @param message   错误话字段路径
 */
public record BalanceSpec(boolean enabled, String preset, String url, String method, JsonObject headers,
                          String body, String rows, String remaining, String used, String total,
                          String unit, String unitPath, String plan, double scale,
                          String success, String message) {

    public static final String GET = "GET";
    public static final String POST = "POST";

    public BalanceSpec {
        method = method == null || method.isBlank() ? GET : method.strip().toUpperCase(Locale.ROOT);
        headers = headers == null ? new JsonObject() : headers.deepCopy();
        scale = scale == 0 ? 1 : scale;
        preset = blankToNull(preset);
        body = blankToNull(body);
        rows = blankToNull(rows);
        remaining = blankToNull(remaining);
        used = blankToNull(used);
        total = blankToNull(total);
        unit = blankToNull(unit);
        unitPath = blankToNull(unitPath);
        plan = blankToNull(plan);
        success = blankToNull(success);
        message = blankToNull(message);
    }

    public static final BalanceSpec EMPTY = new BalanceSpec(false, null, "", GET, new JsonObject(),
            "", "", "", "", "", "", "", "", 1, "", "");

    public BalanceSpec withEnabled(boolean enabled) {
        return new BalanceSpec(enabled, preset, url, method, headers, body, rows, remaining, used, total,
                unit, unitPath, plan, scale, success, message);
    }

    public boolean hasUrl() {
        return url != null && !url.isBlank();
    }

    /** 写成档案里的 JSON；空项也写，表示"这份配置是完整的、别再回头找预设"。 */
    public JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("enabled", enabled);
        if (preset != null && !preset.isBlank()) o.addProperty("preset", preset);
        o.addProperty("url", nz(url));
        o.addProperty("method", method);
        if (headers != null && headers.size() > 0) o.add("headers", headers.deepCopy());
        o.addProperty("body", nz(body));
        o.addProperty("rows", nz(rows));
        o.addProperty("remaining", nz(remaining));
        o.addProperty("used", nz(used));
        o.addProperty("total", nz(total));
        o.addProperty("unit", nz(unit));
        o.addProperty("unit_path", nz(unitPath));
        o.addProperty("plan", nz(plan));
        o.addProperty("scale", scale);
        o.addProperty("success", nz(success));
        o.addProperty("message", nz(message));
        return o;
    }

    /** 读一份配置，缺的项沿 {@code base}；{@code base} 为 {@code null} 时用 {@link #EMPTY}。 */
    public static BalanceSpec fromJson(JsonObject o, BalanceSpec base) {
        BalanceSpec b = base == null ? EMPTY : base;
        if (o == null) {
            return b;
        }
        return new BalanceSpec(
                bool(o, "enabled", b.enabled),
                str(o, "preset", b.preset),
                str(o, "url", b.url),
                str(o, "method", b.method),
                o.has("headers") && o.get("headers").isJsonObject()
                        && o.getAsJsonObject("headers").size() > 0
                        ? o.getAsJsonObject("headers").deepCopy() : b.headers,
                str(o, "body", b.body),
                str(o, "rows", b.rows),
                str(o, "remaining", b.remaining),
                str(o, "used", b.used),
                str(o, "total", b.total),
                str(o, "unit", b.unit),
                str(o, "unit_path", b.unitPath),
                str(o, "plan", b.plan),
                dbl(o, "scale", b.scale),
                str(o, "success", b.success),
                str(o, "message", b.message));
    }

    /**
     * 一份档案此刻生效的查询配置：档案里没写 → 按 host 找预设；写了 preset 没写 url → 用那个预设；
     * 写了 url → 预设做底、档案里的字段盖上去。没有预设也没自定义是 {@code null}。
     */
    public static BalanceSpec effective(String host, String baseUrl, JsonObject json) {
        String h = host == null || host.isBlank() ? BalancePresets.hostOf(baseUrl) : host;
        BalancePresets.Preset detected = BalancePresets.detect(h);
        if (json == null || json.size() == 0) {
            return detected == null ? null : detected.spec();
        }
        String presetId = str(json, "preset", null);
        BalancePresets.Preset base = presetId != null && !presetId.isBlank()
                ? BalancePresets.byId(presetId) : detected;
        if (base == null && !hasText(json, "url")) {
            return null;
        }
        return fromJson(json, base == null ? EMPTY : base.spec());
    }

    private static boolean hasText(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonPrimitive() && !o.get(key).getAsString().isBlank();
    }

    /** 空串、JSON null、非标量都等于没写：沿用 {@code base} 的同名字段。 */
    private static String str(JsonObject o, String key, String fallback) {
        if (!o.has(key) || !o.get(key).isJsonPrimitive()) {
            return fallback;
        }
        String value = o.get(key).getAsString();
        return value.isBlank() ? fallback : value;
    }

    private static boolean bool(JsonObject o, String key, boolean fallback) {
        if (!o.has(key) || !o.get(key).isJsonPrimitive()) {
            return fallback;
        }
        try {
            return o.get(key).getAsBoolean();
        } catch (RuntimeException notABoolean) {
            return fallback;
        }
    }

    private static double dbl(JsonObject o, String key, double fallback) {
        if (!o.has(key) || !o.get(key).isJsonPrimitive()) {
            return fallback;
        }
        try {
            double v = o.get(key).getAsDouble();
            return Double.isFinite(v) ? v : fallback;
        } catch (RuntimeException notANumber) {
            return fallback;
        }
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }
}
