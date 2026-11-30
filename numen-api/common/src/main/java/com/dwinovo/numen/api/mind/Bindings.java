package com.dwinovo.numen.api.mind;

import com.dwinovo.numen.api.agent.catalog.ThinkingLevel;
import com.dwinovo.numen.api.library.EntryId;
import com.dwinovo.numen.api.store.JsonDoc;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * 她的绑定文件({@code binding.json},在她的家里)的内容:单选的三项库条目({@link Slot})各绑着哪一条、多选的({@link Mount})各挂着哪几条、
 * 她穿的皮肤和她的思考档位。
 * 这个文件长什么样只有这里知道:她的大脑({@link LoopHost})读写它。条目只记 id——条目在她的创建者这台电脑的库里解析,id 建出来就不变,
 * 改名不动它。
 *
 * <pre>{@code
 * {"v": 2, "provider": "my:档案", "persona": "minecraft:小焰", "voice": "my:派蒙", "skills": ["minecraft:mining-and-ores"],
 *  "skin": "<哈希>-<粗细>", "thinking": "high"}
 * }</pre>
 * 多选的一项不在文件里是"没定过",空表是"定成空的"。
 * 第 1 版的一项是 {@code {"by": 绑的人, "id": 条目}} 或只有 id 的字符串,升到第 2 版时取出 id({@link #FORMAT})。皮肤是对签名缓存的引用。
 *
 * <p>不可变:换一项得到新的一份。
 *
 * @param slots 绑着的那几项;没绑的不在表里
 * @param mounted 挂着的那几种,各是一张 id 的表;没定过的不在表里
 * @param skin  穿着的皮肤({@code SkinRef} 的文字写法);默认皮肤是 {@code null}
 * @param thinking 她的思考档位;没选过是 {@link ThinkingLevel#AUTO}(什么思考参数都不发)。档位是她自己的,不在档案里,绑同一份档案的同伴各用各的
 */
public record Bindings(Map<Slot, EntryId> slots, Map<Mount, List<EntryId>> mounted, String skin, ThinkingLevel thinking) {

    /** 文件名。 */
    public static final String FILE = "binding.json";
    /** 文件的版本与升级的那几步。 */
    public static final JsonDoc.Format FORMAT = JsonDoc.Format.of(2).upgrade(1, Bindings::idsOnly);
    /** 什么都没绑、穿着默认皮肤。 */
    public static final Bindings NONE = new Bindings(Map.of(), Map.of(), null, ThinkingLevel.AUTO);

    private static final String SKIN = "skin";
    private static final String THINKING = "thinking";

    public Bindings {
        EnumMap<Slot, EntryId> copy = new EnumMap<>(Slot.class);
        copy.putAll(slots);
        slots = Collections.unmodifiableMap(copy);
        EnumMap<Mount, List<EntryId>> lists = new EnumMap<>(Mount.class);
        mounted.forEach((mount, ids) -> lists.put(mount, List.copyOf(ids)));
        mounted = Collections.unmodifiableMap(lists);
        skin = skin == null || skin.isBlank() ? null : skin;
        thinking = thinking == null ? ThinkingLevel.AUTO : thinking;
    }

    /** 这一项绑着哪一条;没绑是 {@code null}。 */
    public EntryId bound(Slot slot) {
        return slots.get(slot);
    }

    /** 换一项({@code null} = 不绑)。 */
    public Bindings with(Slot slot, EntryId id) {
        EnumMap<Slot, EntryId> next = new EnumMap<>(Slot.class);
        next.putAll(slots);
        if (id == null) {
            next.remove(slot);
        } else {
            next.put(slot, id);
        }
        return new Bindings(next, mounted, skin, thinking);
    }

    /** 这一种挂着哪几条;没定过是 {@code null}。 */
    public List<EntryId> mounted(Mount mount) {
        return mounted.get(mount);
    }

    /** 这一种换成挂着这几条(空表是定成一条也不挂)。 */
    public Bindings mounting(Mount mount, List<EntryId> ids) {
        EnumMap<Mount, List<EntryId>> next = new EnumMap<>(Mount.class);
        next.putAll(mounted);
        next.put(mount, ids);
        return new Bindings(slots, next, skin, thinking);
    }

    /** 换一张皮肤({@code null} = 默认皮肤)。 */
    public Bindings wearing(String ref) {
        return new Bindings(slots, mounted, ref, thinking);
    }

    /** 换她的思考档位。 */
    public Bindings thinkingAt(ThinkingLevel level) {
        return new Bindings(slots, mounted, skin, level);
    }

    /** 什么都没记:这样的绑定不留文件。 */
    public boolean isEmpty() {
        return slots.isEmpty() && mounted.isEmpty() && skin == null && thinking == ThinkingLevel.AUTO;
    }

    /** 读文件的内容(已升到当前版本)。条目名写坏了的一项当作没绑、没挂——它指不到任何东西。 */
    public static Bindings read(JsonObject o) {
        EnumMap<Slot, EntryId> slots = new EnumMap<>(Slot.class);
        for (Slot slot : Slot.values()) {
            EntryId id = o.get(slot.wire()) instanceof JsonPrimitive p ? EntryId.parse(p.getAsString()) : null;
            if (id != null) {
                slots.put(slot, id);
            }
        }
        EnumMap<Mount, List<EntryId>> mounted = new EnumMap<>(Mount.class);
        for (Mount mount : Mount.values()) {
            if (o.get(mount.wire()) instanceof JsonArray ids) {
                List<EntryId> read = new ArrayList<>();
                ids.forEach(e -> {
                    EntryId id = e instanceof JsonPrimitive p ? EntryId.parse(p.getAsString()) : null;
                    if (id != null) {
                        read.add(id);
                    }
                });
                mounted.put(mount, read);
            }
        }
        return new Bindings(slots, mounted, o.get(SKIN) instanceof JsonPrimitive p ? p.getAsString() : null,
                o.get(THINKING) instanceof JsonPrimitive t ? ThinkingLevel.byId(t.getAsString()) : ThinkingLevel.AUTO);
    }

    public JsonObject toJson() {
        JsonObject o = new JsonObject();
        slots.forEach((slot, id) -> o.addProperty(slot.wire(), id.toString()));
        mounted.forEach((mount, ids) -> {
            JsonArray list = new JsonArray();
            ids.forEach(id -> list.add(id.toString()));
            o.add(mount.wire(), list);
        });
        if (skin != null) {
            o.addProperty(SKIN, skin);
        }
        if (thinking != ThinkingLevel.AUTO) {
            o.addProperty(THINKING, thinking.id());
        }
        return o;
    }

    /** 第 1 版升第 2 版:写成 {@code {"by": …, "id": …}} 的一项只留 id;本来就只有 id 的照旧。 */
    private static JsonObject idsOnly(JsonObject v1) {
        for (Slot slot : Slot.values()) {
            if (v1.get(slot.wire()) instanceof JsonObject bound) {
                if (bound.get("id") instanceof JsonPrimitive id) {
                    v1.add(slot.wire(), id);
                } else {
                    v1.remove(slot.wire());
                }
            }
        }
        return v1;
    }
}
