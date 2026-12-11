package com.dwinovo.numen.api.agent.catalog;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import java.util.Map;
import java.util.TreeMap;

/** 把 models.dev 的完整 {@code api.json} 裁成随包快照的格式(只给更新快照的工具用,不随游戏发出)。 */
final class ModelsDevSlim {

    private ModelsDevSlim() {}

    /**
     * 把完整的 {@code api.json} 裁成只含我们用到的字段的文本:一个厂家一行,按厂家 id 排序,
     * 这样随包快照每次更新的差异只落在真正变了的厂家上。
     */
    static String slim(String fullJson) {
        JsonObject root = JsonParser.parseString(fullJson).getAsJsonObject();
        Map<String, JsonObject> sorted = new TreeMap<>();
        for (var e : root.entrySet()) {
            sorted.put(e.getKey(), slimProvider(e.getKey(), e.getValue().getAsJsonObject()));
        }
        StringBuilder sb = new StringBuilder("{\n");
        boolean first = true;
        for (var e : sorted.entrySet()) {
            if (!first) sb.append(",\n");
            first = false;
            sb.append(new JsonPrimitive(e.getKey())).append(':').append(e.getValue());
        }
        return sb.append("\n}\n").toString();
    }

    private static JsonObject slimProvider(String id, JsonObject p) {
        JsonObject out = new JsonObject();
        copy(p, out, "name", "npm", "api", "doc");
        JsonObject models = new JsonObject();
        if (p.has("models") && p.get("models").isJsonObject()) {
            for (var e : p.getAsJsonObject("models").entrySet()) {
                models.add(e.getKey(), slimModel(e.getValue().getAsJsonObject()));
            }
        }
        out.add("models", models);
        return out;
    }

    private static JsonObject slimModel(JsonObject m) {
        JsonObject out = new JsonObject();
        copy(m, out, "name", "status", "release_date", "reasoning", "tool_call", "temperature",
                "reasoning_options", "interleaved");
        JsonObject limit = ModelsDev.obj(m, "limit");
        if (limit.size() > 0) {
            JsonObject l = new JsonObject();
            copy(limit, l, "context", "output");
            out.add("limit", l);
        }
        JsonObject modalities = ModelsDev.obj(m, "modalities");
        if (modalities.has("input")) {
            JsonObject mo = new JsonObject();
            mo.add("input", modalities.get("input"));
            out.add("modalities", mo);
        }
        JsonObject cost = ModelsDev.obj(m, "cost");
        if (cost.size() > 0) {
            JsonObject c = new JsonObject();
            copy(cost, c, "input", "output", "cache_read", "cache_write");
            out.add("cost", c);
        }
        if (m.has("provider") && m.get("provider").isJsonObject()) {
            JsonObject route = new JsonObject();
            copy(m.getAsJsonObject("provider"), route, "npm", "api");
            if (route.size() > 0) out.add("provider", route);
        }
        return out;
    }

    private static void copy(JsonObject from, JsonObject to, String... keys) {
        for (String k : keys) {
            if (from.has(k) && !from.get(k).isJsonNull()) to.add(k, from.get(k));
        }
    }
}
