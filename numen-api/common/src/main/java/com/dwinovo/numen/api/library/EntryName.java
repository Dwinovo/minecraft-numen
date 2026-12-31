package com.dwinovo.numen.api.library;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

/** 目录条目的名称由其标记文件决定。单文件只有 JSON 有独立的展示名,其余用文件名。 */
public final class EntryName {

    private static final String KEY = "name";

    private EntryName() {}

    /** 这一条给人看的名字,从货架内存里的那份正文读({@link Shelf.Item#text})。 */
    public static String of(LibraryKind kind, Shelf.Item item) {
        if (kind.isDirectory()) return kind.check().of(item.id(), item.text()).name();
        String named = named(kind.suffix(), item.text());
        return named == null || named.isBlank() ? item.id().name() : named.strip();
    }

    /** 只替换 JSON 条目的名字,名字等于文件名就省去该项。 */
    public static String with(LibraryKind kind, EntryId id, String text, String name) {
        boolean own = name != null && !name.strip().isEmpty() && !name.strip().equals(id.name());
        if (!kind.isDirectory() && kind.suffix().endsWith(".json")) {
            JsonObject o = JsonParser.parseString(text).getAsJsonObject();
            o.remove(KEY);
            if (own) {
                JsonObject out = new JsonObject();
                out.addProperty(KEY, name.strip());
                o.entrySet().forEach(e -> out.add(e.getKey(), e.getValue()));
                return out.toString();
            }
            return o.toString();
        }
        throw new IllegalArgumentException(kind.dir() + " entries have no name of their own: the name is the file name");
    }

    private static String named(String head, String text) {
        if (head.endsWith(".json")) {
            try {
                JsonElement root = JsonParser.parseString(text);
                return root instanceof JsonObject o && o.get(KEY) instanceof JsonPrimitive p ? p.getAsString() : null;
            } catch (RuntimeException unreadable) {
                return null;   // 读不通的条目没有名字可言,界面另标"读不通"
            }
        }
        return null;
    }
}
