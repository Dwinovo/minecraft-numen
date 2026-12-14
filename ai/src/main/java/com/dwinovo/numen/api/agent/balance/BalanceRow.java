package com.dwinovo.numen.api.agent.balance;

import com.google.gson.JsonObject;

import java.util.Locale;

/**
 * 余额查询结果里的一行——一个钱包、一份套餐额度。金额可能只有剩余，也可能只有已用与总量；
 * {@code unit} 是厂家回给币种或预设写死的币种。
 */
public record BalanceRow(Double remaining, Double used, Double total, String unit, String plan) {

    public JsonObject toJson() {
        JsonObject o = new JsonObject();
        if (remaining != null) o.addProperty("remaining", remaining);
        if (used != null) o.addProperty("used", used);
        if (total != null) o.addProperty("total", total);
        if (unit != null && !unit.isBlank()) o.addProperty("unit", unit);
        if (plan != null && !plan.isBlank()) o.addProperty("plan", plan);
        return o;
    }

    public static BalanceRow fromJson(JsonObject o) {
        return new BalanceRow(
                number(o, "remaining"), number(o, "used"), number(o, "total"),
                text(o, "unit"), text(o, "plan"));
    }

    private static Double number(JsonObject o, String key) {
        if (!o.has(key) || !o.get(key).isJsonPrimitive()) {
            return null;
        }
        try {
            double v = o.get(key).getAsDouble();
            return Double.isFinite(v) ? v : null;
        } catch (RuntimeException notANumber) {
            return null;
        }
    }

    private static String text(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : null;
    }

    /** 一行的人话：{@code ¥12.34}、{@code $1.20}，没有剩余时写 {@code 已用/总量}。 */
    public String display() {
        String suffix = unitSuffix(unit);
        if (remaining != null) {
            return amount(remaining, suffix);
        }
        if (used != null && total != null) {
            return amount(used, suffix) + " / " + amount(total, suffix);
        }
        if (total != null) {
            return amount(total, suffix);
        }
        if (used != null) {
            return amount(used, suffix);
        }
        return "";
    }

    private static String unitSuffix(String unit) {
        if (unit == null || unit.isBlank()) {
            return "";
        }
        return switch (unit.toUpperCase(Locale.ROOT)) {
            case "CNY", "RMB" -> "¥";
            case "USD" -> "$";
            case "EUR" -> "€";
            case "GBP" -> "£";
            case "JPY" -> "¥";
            default -> " " + unit;
        };
    }

    private static String amount(double value, String suffix) {
        String n = String.format(Locale.ROOT, "%,.2f", value);
        return suffix.startsWith(" ") ? n + suffix : suffix + n;
    }
}
