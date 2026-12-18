package com.dwinovo.numen.api.mind;

import com.dwinovo.numen.api.agent.inbox.EventQueue;
import com.dwinovo.numen.api.agent.loop.Cause;
import com.dwinovo.numen.api.agent.loop.Hold;
import com.dwinovo.numen.api.agent.loop.LoopStatus;
import com.dwinovo.numen.api.agent.loop.Phase;
import com.dwinovo.numen.api.agent.provider.Usage;
import com.dwinovo.numen.api.library.EntryId;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * 一只同伴此刻的样子,界面要读的全部状态:内核的快照({@link LoopStatus})加上大脑这一头才知道的几样——此刻能不能整理/清空
 * (和理由的语言键)、长期目标、token 台账、上下文水位、绑定。她的大脑({@link LoopHost})在主人的客户端上算一次、变了才交给界面
 * ({@link FeedEncoder}),界面只读不算。这里面没有一个翻译过的字:原因、理由、在做的事都是语言键加现场的词,界面按主人的语言翻。
 *
 * @param phase           内核在做的那件事;{@code null} = 闲
 * @param hold            停牌;{@code null} = 没有
 * @param holdReason      停牌带着的原因
 * @param goal            长期目标({@code GoalState} 的 JSON);没有是 {@code null}
 * @param outstanding    结果还会来的工具调用的 id(在飞的与排着的):历史里没结果又不在这里的调用是被切断的
 * @param compactProblem  现在不能整理的理由(语言键);{@code null} = 能
 * @param clearProblem    现在不能清空的理由;{@code null} = 能
 * @param messages        她此刻的上下文里有几条消息
 * @param bindings        她绑着的那几项(档案、人设、声线)各是哪一条;没绑的不在表里。声线由客户端据此朗读
 * @param mounted         她挂着的那几种各是哪几条(技能);界面据此画开关,库里找不到的标缺失
 * @param chatName        聊天框里发言用的名字(人设名或同伴名)
 * @param skinId          她穿着的皮肤(签名缓存里的引用);默认皮肤是 {@code null}
 * @param origin          她这一轮是被什么叫醒的({@link TurnOrigin});还没有过一轮是 {@code null}
 */
public record CompanionState(Phase phase, Hold hold, Cause holdReason, boolean backgroundWork,
                             LoopStatus.Doing activity, double compactProgress, List<EventQueue.Preview> queued,
                             String compactProblem, String clearProblem, JsonObject goal,
                             long totalTokens, Usage usageSum, Usage usageLast, long wastedTokens, int wasteCount,
                             int contextPercent, int window, Map<Slot, EntryId> bindings, Map<Mount, List<EntryId>> mounted,
                             ChatName chatName, String skinId, List<String> outstanding, int messages, TurnOrigin origin) {

    public CompanionState {
        queued = List.copyOf(queued);
        outstanding = List.copyOf(outstanding);
        EnumMap<Slot, EntryId> copy = new EnumMap<>(Slot.class);
        copy.putAll(bindings);
        bindings = Collections.unmodifiableMap(copy);
        EnumMap<Mount, List<EntryId>> lists = new EnumMap<>(Mount.class);
        mounted.forEach((mount, ids) -> lists.put(mount, List.copyOf(ids)));
        mounted = Collections.unmodifiableMap(lists);
        chatName = chatName == null ? ChatName.PERSONA : chatName;
    }

    /** 这一项绑着哪一条;没绑是 {@code null}。 */
    public EntryId binding(Slot slot) {
        return bindings.get(slot);
    }

    /** 这一种挂着哪几条;还没听说过是空表。 */
    public List<EntryId> mounted(Mount mount) {
        return mounted.getOrDefault(mount, List.of());
    }

    /** 还没听说过她的任何事时的样子:闲着,什么都没排,没有目标。 */
    public static CompanionState idle() {
        return new CompanionState(null, null, null, false, null, 0.0, List.of(), null, null, null, 0, Usage.ZERO,
                Usage.ZERO, 0, 0, 0, 0, Map.of(), Map.of(), ChatName.PERSONA, null, List.of(), 0, null);
    }

    /** 大脑或身体在干活:等模型、跑工具、整理记忆,或手上有后台的活。 */
    public boolean busy() {
        return phase != null || backgroundWork;
    }

    // ---- 上线的样子 ----

    public JsonObject toJson() {
        JsonObject o = new JsonObject();
        put(o, "phase", phase == null ? null : phase.name());
        put(o, "hold", hold == null ? null : hold.name());
        if (holdReason != null) {
            o.add("holdReason", cause(holdReason));
        }
        o.addProperty("background", backgroundWork);
        if (activity != null) {
            JsonObject a = new JsonObject();
            a.addProperty("key", activity.key());
            a.add("args", strings(activity.args()));
            o.add("activity", a);
        }
        o.addProperty("compactProgress", compactProgress);
        JsonArray previews = new JsonArray();
        for (EventQueue.Preview p : queued) {
            previews.add(preview(p));
        }
        o.add("queued", previews);
        put(o, "compactProblem", compactProblem);
        put(o, "clearProblem", clearProblem);
        if (goal != null) {
            o.add("goal", goal);
        }
        o.addProperty("totalTokens", totalTokens);
        o.add("usageSum", usage(usageSum));
        o.add("usageLast", usage(usageLast));
        o.addProperty("wastedTokens", wastedTokens);
        o.addProperty("wasteCount", wasteCount);
        o.addProperty("contextPercent", contextPercent);
        o.addProperty("window", window);
        JsonObject bound = new JsonObject();
        bindings.forEach((slot, id) -> bound.addProperty(slot.wire(), id.toString()));
        o.add("bindings", bound);
        JsonObject mounts = new JsonObject();
        mounted.forEach((mount, ids) -> mounts.add(mount.wire(), strings(ids.stream().map(EntryId::toString).toList())));
        o.add("mounted", mounts);
        o.addProperty("chatName", chatName.wire());
        put(o, "skinId", skinId);
        o.add("outstanding", strings(outstanding));
        o.addProperty("messages", messages);
        if (origin != null) {
            o.add("origin", origin.toJson());
        }
        return o;
    }

    public static CompanionState fromJson(JsonObject o) {
        LoopStatus.Doing doing = null;
        if (o.get("activity") instanceof JsonObject a) {
            doing = new LoopStatus.Doing(string(a, "key"), list(a.get("args")));
        }
        List<EventQueue.Preview> previews = new ArrayList<>();
        if (o.get("queued") instanceof JsonArray arr) {
            for (JsonElement e : arr) {
                JsonObject p = e.getAsJsonObject();
                previews.add(preview(p));
            }
        }
        return new CompanionState(
                string(o, "phase") == null ? null : Phase.valueOf(string(o, "phase")),
                string(o, "hold") == null ? null : Hold.valueOf(string(o, "hold")),
                o.get("holdReason") instanceof JsonObject c ? cause(c) : null,
                o.has("background") && o.get("background").getAsBoolean(), doing,
                o.has("compactProgress") ? o.get("compactProgress").getAsDouble() : 0.0, previews,
                string(o, "compactProblem"), string(o, "clearProblem"),
                o.get("goal") instanceof JsonObject g ? g : null,
                longOf(o, "totalTokens"), usage(o.getAsJsonObject("usageSum")), usage(o.getAsJsonObject("usageLast")),
                longOf(o, "wastedTokens"), (int) longOf(o, "wasteCount"), (int) longOf(o, "contextPercent"),
                (int) longOf(o, "window"), bindings(o.get("bindings")), mounted(o.get("mounted")),
                ChatName.parse(string(o, "chatName")),
                string(o, "skinId"),
                list(o.get("outstanding")), (int) longOf(o, "messages"),
                o.get("origin") instanceof JsonObject origin ? TurnOrigin.fromJson(origin) : null);
    }

    // ---- 小件:绑定、原因、预览、用量的 JSON ----

    private static Map<Slot, EntryId> bindings(JsonElement el) {
        Map<Slot, EntryId> out = new EnumMap<>(Slot.class);
        if (el instanceof JsonObject all) {
            for (Slot slot : Slot.values()) {
                EntryId id = all.has(slot.wire()) ? EntryId.parse(string(all, slot.wire())) : null;
                if (id != null) {
                    out.put(slot, id);
                }
            }
        }
        return out;
    }

    private static Map<Mount, List<EntryId>> mounted(JsonElement el) {
        Map<Mount, List<EntryId>> out = new EnumMap<>(Mount.class);
        if (el instanceof JsonObject all) {
            for (Mount mount : Mount.values()) {
                if (all.has(mount.wire())) {
                    out.put(mount, list(all.get(mount.wire())).stream().map(EntryId::parse)
                            .filter(java.util.Objects::nonNull).toList());
                }
            }
        }
        return out;
    }

    public static JsonObject cause(Cause cause) {
        JsonObject o = new JsonObject();
        o.addProperty("code", cause.code());
        o.add("args", strings(cause.args()));
        return o;
    }

    public static Cause cause(JsonObject o) {
        return new Cause(string(o, "code"), list(o.get("args")));
    }

    static JsonObject preview(EventQueue.Preview p) {
        JsonObject o = new JsonObject();
        o.addProperty("seq", p.seq());
        o.addProperty("type", p.type());
        o.addProperty("text", p.text());
        put(o, "speaker", p.speaker());
        if (!p.pictures().isEmpty()) {
            o.add("pictures", com.dwinovo.numen.api.agent.llm.PictureRefs.write(p.pictures()));
        }
        return o;
    }

    static EventQueue.Preview preview(JsonObject o) {
        return new EventQueue.Preview(o.get("seq").getAsLong(), string(o, "type"), string(o, "text"),
                string(o, "speaker"), com.dwinovo.numen.api.agent.llm.PictureRefs.read(o.get("pictures")));
    }

    private static JsonObject usage(Usage u) {
        JsonObject o = new JsonObject();
        o.addProperty("input", u.input());
        o.addProperty("output", u.output());
        o.addProperty("cacheRead", u.cacheRead());
        o.addProperty("cacheWrite", u.cacheWrite());
        return o;
    }

    private static Usage usage(JsonObject o) {
        return o == null ? Usage.ZERO
                : new Usage(longOf(o, "input"), longOf(o, "output"), longOf(o, "cacheRead"), longOf(o, "cacheWrite"));
    }

    static JsonArray strings(List<String> values) {
        JsonArray a = new JsonArray();
        values.forEach(a::add);
        return a;
    }

    static List<String> list(JsonElement el) {
        List<String> out = new ArrayList<>();
        if (el instanceof JsonArray a) {
            a.forEach(e -> out.add(e.getAsString()));
        }
        return out;
    }

    static void put(JsonObject o, String key, String value) {
        if (value != null) {
            o.addProperty(key, value);
        }
    }

    static String string(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e == null || e.isJsonNull() ? null : e.getAsString();
    }

    private static long longOf(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsLong() : 0L;
    }
}
