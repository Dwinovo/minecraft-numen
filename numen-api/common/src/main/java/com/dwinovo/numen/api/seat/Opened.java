package com.dwinovo.numen.api.seat;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;

/**
 * {@link SeatMethods#SEAT_OPEN} 的答复:座位坐上了,她此刻的全部状态——一次取齐,之后的变化由通知接着说。
 *
 * @param generation   她的身体此刻的代数;身体从没进过世界是 0
 * @param catalog      此刻的目录版本;和手里的不同就再取一次
 * @param conversation 她当前的会话与对话记录要重放的行({@link ConversationOpened})
 * @param queue        她队列里的全部事件,按编号;客户端的队列以它为准
 */
public record Opened(long generation, String catalog, ConversationOpened conversation, List<SeatEvent> queue) {

    public Opened {
        queue = List.copyOf(queue);
    }

    JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("generation", generation);
        o.addProperty("catalog", catalog);
        o.add("conversation", conversation.toJson());
        JsonArray events = new JsonArray();
        queue.forEach(event -> events.add(event.toJson()));
        o.add("queue", events);
        return o;
    }

    static Opened fromJson(JsonObject o) {
        List<SeatEvent> events = new ArrayList<>();
        o.getAsJsonArray("queue").forEach(e -> events.add(SeatEvent.fromJson(e.getAsJsonObject())));
        return new Opened(o.get("generation").getAsLong(), o.get("catalog").getAsString(),
                ConversationOpened.fromJson(o.getAsJsonObject("conversation")), events);
    }
}
