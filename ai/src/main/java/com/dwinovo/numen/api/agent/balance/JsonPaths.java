package com.dwinovo.numen.api.agent.balance;

import com.google.gson.JsonElement;

/**
 * 最小的 JSON 取值路径：{@code data.balance_infos[0].total_balance}；{@code |} 分隔备选路径，
 * 前一条取不到数字/文字时换下一条。只服务余额提取，不实现完整 JSONPath。
 */
public final class JsonPaths {

    private JsonPaths() {}

    /** 按路径取节点；空路径是根。备选里第一个非 {@code null} 的。 */
    public static JsonElement get(JsonElement root, String path) {
        if (root == null || path == null || path.isBlank()) {
            return root;
        }
        for (String alternative : path.split("\\|")) {
            JsonElement found = one(root, alternative.strip());
            if (found != null && !found.isJsonNull()) {
                return found;
            }
        }
        return null;
    }

    /** 按路径取数字；数字字符串（可带千分位）也认。备选里第一个能读成有限数的。 */
    public static Double number(JsonElement root, String path) {
        if (root == null || path == null || path.isBlank()) {
            return null;
        }
        for (String alternative : path.split("\\|")) {
            Double v = toDouble(one(root, alternative.strip()));
            if (v != null) {
                return v;
            }
        }
        return null;
    }

    /** 按路径取文字；数字也转成文字。 */
    public static String text(JsonElement root, String path) {
        if (root == null || path == null || path.isBlank()) {
            return null;
        }
        for (String alternative : path.split("\\|")) {
            JsonElement e = one(root, alternative.strip());
            if (e != null && e.isJsonPrimitive()) {
                String s = e.getAsString();
                if (!s.isBlank()) {
                    return s;
                }
            }
        }
        return null;
    }

    /** 按路径取布尔；{@code "true"}/{@code "false"} 也认。 */
    public static Boolean bool(JsonElement root, String path) {
        if (root == null || path == null || path.isBlank()) {
            return null;
        }
        for (String alternative : path.split("\\|")) {
            JsonElement e = one(root, alternative.strip());
            if (e == null || !e.isJsonPrimitive()) {
                continue;
            }
            try {
                if (e.getAsJsonPrimitive().isBoolean()) {
                    return e.getAsBoolean();
                }
                String s = e.getAsString().strip();
                if ("true".equalsIgnoreCase(s)) return true;
                if ("false".equalsIgnoreCase(s)) return false;
            } catch (RuntimeException ignored) {
                // 不是布尔，换下一条
            }
        }
        return null;
    }

    private static Double toDouble(JsonElement e) {
        if (e == null || !e.isJsonPrimitive()) {
            return null;
        }
        try {
            double v;
            if (e.getAsJsonPrimitive().isString()) {
                String s = e.getAsString().strip().replace(",", "");
                if (s.isEmpty()) return null;
                v = Double.parseDouble(s);
            } else {
                v = e.getAsDouble();
            }
            return Double.isFinite(v) ? v : null;
        } catch (RuntimeException notANumber) {
            return null;
        }
    }

    private static JsonElement one(JsonElement root, String path) {
        if (path.isEmpty()) {
            return root;
        }
        JsonElement cur = root;
        int i = 0;
        while (i < path.length()) {
            char c = path.charAt(i);
            if (c == '.') {
                i++;
                continue;
            }
            if (c == '[') {
                int close = path.indexOf(']', i);
                if (close < 0) {
                    return null;
                }
                int index;
                try {
                    index = Integer.parseInt(path.substring(i + 1, close).strip());
                } catch (NumberFormatException notAnIndex) {
                    return null;
                }
                if (cur == null || !cur.isJsonArray() || index < 0 || index >= cur.getAsJsonArray().size()) {
                    return null;
                }
                cur = cur.getAsJsonArray().get(index);
                i = close + 1;
                continue;
            }
            int end = i;
            while (end < path.length() && path.charAt(end) != '.' && path.charAt(end) != '[') {
                end++;
            }
            String name = path.substring(i, end);
            if (cur == null || !cur.isJsonObject()) {
                return null;
            }
            cur = cur.getAsJsonObject().get(name);
            i = end;
        }
        return cur;
    }
}
