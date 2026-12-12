package com.dwinovo.numen.api.mind;

import com.dwinovo.numen.api.agent.inbox.EventQueue;
import com.dwinovo.numen.api.agent.loop.Cause;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;

/**
 * 大脑推给主人界面的东西:循环里发生的事里界面要画、要听的那些。大脑按刻攒成一包({@link FeedEncoder}),
 * 界面照序往它的视图里放,不判断、不推断。
 *
 * <p>只有展示要的:内核的 {@code LoopEvent} 带着整份回复和工具参数,面板要的行从对话记录来(服务端落了盘的才是记录),
 * 所以不原样搬。一条回复的正文在这里只是正在长的那一段({@link Delta}),成形之后以服务端推来的行为准。
 */
public sealed interface Feed {

    /** 要调一次模型了:打字机清空,语音开一轮。{@code ownerSpoke}:主人的话还没被回应(语音硬停上一轮)。 */
    record TurnStart(boolean ownerSpoke) implements Feed {}

    /** 流式回复长出来一段(同一刻里的合并成一条)。 */
    record Delta(String content, String reasoning) implements Feed {}

    /** 她的一条回复落了库。有工具调用时 {@code content} 是开工前顺嘴的一句。 */
    record Replied(String content, boolean hasToolCalls) implements Feed {}

    /** 这次调用没落库就结束了(失败、被切断,或她这一轮没有要说的):半截文字作废,语音收尾。 */
    record TurnCut() implements Feed {}

    /** 执行了一次切断(停止、死亡、登出……):语音闭嘴,头顶的残句收起。 */
    record Halted() implements Feed {}

    /** 调用失败而且不再重试:该让主人看见了。 */
    record Failed(Cause cause) implements Feed {}

    /** 她发不了请求(没绑档案、没填 key):配置问题不能静默。 */
    record Blocked(Cause cause) implements Feed {}

    /** 排着的输入(整份,变了才发)。 */
    record Pending(List<EventQueue.Preview> items) implements Feed {

        public Pending {
            items = List.copyOf(items);
        }
    }

    /** 她此刻的样子(整份,变了才发)。 */
    record Status(CompanionState state) implements Feed {}

    // ---- 上线的样子 ----

    default JsonObject toJson() {
        return switch (this) {
            case TurnStart t -> {
                JsonObject o = tagged("turn_start");
                o.addProperty("ownerSpoke", t.ownerSpoke());
                yield o;
            }
            case Delta d -> {
                JsonObject o = tagged("delta");
                o.addProperty("content", d.content());
                o.addProperty("reasoning", d.reasoning());
                yield o;
            }
            case Replied r -> {
                JsonObject o = tagged("replied");
                o.addProperty("content", r.content());
                o.addProperty("hasToolCalls", r.hasToolCalls());
                yield o;
            }
            case TurnCut t -> tagged("turn_cut");
            case Halted h -> tagged("halted");
            case Failed f -> {
                JsonObject o = tagged("failed");
                o.add("cause", CompanionState.cause(f.cause()));
                yield o;
            }
            case Blocked b -> {
                JsonObject o = tagged("blocked");
                o.add("cause", CompanionState.cause(b.cause()));
                yield o;
            }
            case Pending p -> {
                JsonObject o = tagged("pending");
                JsonArray items = new JsonArray();
                p.items().forEach(i -> items.add(CompanionState.preview(i)));
                o.add("items", items);
                yield o;
            }
            case Status s -> {
                JsonObject o = tagged("status");
                o.add("state", s.state().toJson());
                yield o;
            }
        };
    }

    static JsonArray toJson(List<Feed> events) {
        JsonArray a = new JsonArray();
        events.forEach(e -> a.add(e.toJson()));
        return a;
    }

    /** 读不懂的一条(新版本加的种类)跳过,其余照常。 */
    static List<Feed> listFromJson(JsonArray array) {
        List<Feed> out = new ArrayList<>();
        for (JsonElement e : array) {
            Feed f = fromJson(e.getAsJsonObject());
            if (f != null) {
                out.add(f);
            }
        }
        return out;
    }

    static Feed fromJson(JsonObject o) {
        String kind = CompanionState.string(o, "kind");
        if (kind == null) {
            return null;
        }
        return switch (kind) {
            case "turn_start" -> new TurnStart(o.get("ownerSpoke").getAsBoolean());
            case "delta" -> new Delta(CompanionState.string(o, "content"), CompanionState.string(o, "reasoning"));
            case "replied" -> new Replied(CompanionState.string(o, "content"), o.get("hasToolCalls").getAsBoolean());
            case "turn_cut" -> new TurnCut();
            case "halted" -> new Halted();
            case "failed" -> new Failed(CompanionState.cause(o.getAsJsonObject("cause")));
            case "blocked" -> new Blocked(CompanionState.cause(o.getAsJsonObject("cause")));
            case "pending" -> {
                List<EventQueue.Preview> items = new ArrayList<>();
                for (JsonElement p : o.getAsJsonArray("items")) {
                    items.add(CompanionState.preview(p.getAsJsonObject()));
                }
                yield new Pending(items);
            }
            case "status" -> new Status(CompanionState.fromJson(o.getAsJsonObject("state")));
            default -> null;
        };
    }

    /** 每种事件的 JSON 都是 {@code {"kind":…}} 加它自己的字段。 */
    static JsonObject tagged(String kind) {
        JsonObject o = new JsonObject();
        o.addProperty("kind", kind);
        return o;
    }
}
