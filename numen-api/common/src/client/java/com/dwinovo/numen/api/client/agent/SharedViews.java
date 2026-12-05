package com.dwinovo.numen.api.client.agent;

import com.google.gson.JsonObject;
import com.google.gson.JsonArray;
import java.util.*;

/** 服务端过滤过的共享记录;用稳定编号合并确认、翻页与实时更新。断线后不跨服务器缓存。 */
public final class SharedViews {
    private static final Map<UUID, JsonObject> views = new HashMap<>();
    private SharedViews() {}
    public static void clear() { views.clear(); }
    public static JsonObject get(UUID id) { return views.get(id); }
    public static void replace(UUID id, JsonObject incoming) {
        if (!incoming.get("available").getAsBoolean()) { views.remove(id); return; }
        JsonObject old = views.get(id);
        Map<String, JsonObject> rows = new LinkedHashMap<>();
        if (old != null) for (var r : old.getAsJsonArray("rows")) rows.put(r.getAsJsonObject().get("id").getAsString(), r.getAsJsonObject());
        Set<String> removed = new HashSet<>();
        if (incoming.has("removed")) for (var removedId : incoming.getAsJsonArray("removed")) removed.add(removedId.getAsString());
        removed.forEach(rows::remove);
        for (var r : incoming.getAsJsonArray("rows")) rows.put(r.getAsJsonObject().get("id").getAsString(), r.getAsJsonObject());
        boolean trimmed = false;
        while (rows.size() > com.dwinovo.numen.api.brain.SharedChatBook.HISTORY_LIMIT) {
            var oldest = rows.values().stream().filter(r -> java.util.Set.of("ANSWERED","DENIED","CANCELLED","FAILED")
                    .contains(r.get("state").getAsString())).min(Comparator.comparingLong(r -> r.get("created").getAsLong())).orElseThrow();
            rows.remove(oldest.get("id").getAsString());
            trimmed = true;
        }
        JsonObject next = incoming.deepCopy();
        JsonArray all = new JsonArray();
        rows.values().stream().sorted(Comparator.comparingLong(r -> r.get("created").getAsLong())).forEach(all::add);
        next.add("rows", all);
        if (old != null && !incoming.get("olderPage").getAsBoolean()
                && !removed.contains(old.get("olderCursor").getAsString())) {
            next.add("hasMore", old.get("hasMore"));
            next.add("olderCursor", old.get("olderCursor"));
        }
        if (trimmed && !all.isEmpty()) next.addProperty("olderCursor",all.get(0).getAsJsonObject().get("id").getAsString());
        views.put(id, next);
    }
}
