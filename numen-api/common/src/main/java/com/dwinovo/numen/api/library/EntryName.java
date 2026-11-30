package com.dwinovo.numen.api.library;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 库里一条给人看的名字。条目的身份是 {@link EntryId}(命名空间加文件名),建出来就不变;名字是内容里的一项,改名只改这一项,
 * 按 id 记着的一切(她的绑定、偏好里的开关)都不用动。
 *
 * <p>名字住在哪,看带名字的那个文件(文件型的库是条目本身,目录型的是 {@link LibraryKind#marker})是什么写法:
 * <ul>
 *   <li>{@code .md}:开头元信息({@link FrontMatter})的 {@code name:};</li>
 *   <li>{@code .json}:顶层的 {@code "name"};</li>
 *   <li>别的写法(Lua 模块):没有名字这一项,名字就是文件名。</li>
 * </ul>
 * 没写名字的条目,名字就是文件名;写成和文件名一样的名字不落进文件,随模组带来的条目改了别处、没改名时还是原来那个文件。
 */
public final class EntryName {

    private static final String KEY = "name";

    private EntryName() {}

    /** 这一条给人看的名字,从货架内存里的那份正文读({@link Shelf.Item#text})。 */
    public static String of(LibraryKind kind, Shelf.Item item) {
        String named = named(head(kind), item.text());
        return named == null || named.isBlank() ? item.id().name() : named.strip();
    }

    /**
     * 把名字写进一条文件型条目,返回落盘的那一份。名字和文件名一样就不写。只动名字这一项:
     * <ul>
     *   <li>{@code .md}:{@code text} 是新的正文;元信息里别的键(玩家手写或下载来的 {@code description:}、{@code author:}……)从
     *       {@code before} 原样留下、次序不变,{@code name:} 在原处换掉,原来没有就加在最前面;</li>
     *   <li>{@code .json}:{@code text} 是新的整份内容,只换 {@code "name"}。</li>
     * </ul>
     *
     * @param before 这一条现在落盘的那一份;新建是 {@code null}
     * @throws IllegalArgumentException 这种库的写法里没有名字这一项,或 {@code .json} 的正文不是一个对象
     */
    public static String with(LibraryKind kind, EntryId id, String before, String text, String name) {
        String head = head(kind);
        boolean own = name != null && !name.strip().isEmpty() && !name.strip().equals(id.name());
        if (head.endsWith(".md")) {
            Map<String, String> kept = new LinkedHashMap<>();
            if (before != null) {
                kept.putAll(FrontMatter.parse(before).frontmatter());
            }
            kept.putAll(FrontMatter.parse(text).frontmatter());
            Map<String, String> fields = new LinkedHashMap<>();
            if (own && !kept.containsKey(KEY)) {
                fields.put(KEY, name.strip());
            }
            kept.forEach((key, value) -> {
                if (!KEY.equals(key)) {
                    fields.put(key, value);
                } else if (own) {
                    fields.put(KEY, name.strip());
                }
            });
            return FrontMatter.write(fields, FrontMatter.parse(text).content().strip() + "\n");
        }
        if (head.endsWith(".json")) {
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

    private static String head(LibraryKind kind) {
        return kind.isDirectory() ? kind.marker() : kind.suffix();
    }

    private static String named(String head, String text) {
        if (head.endsWith(".md")) {
            return FrontMatter.parse(text).frontmatter().get(KEY);
        }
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
