package com.dwinovo.numen.api.seat;

import com.dwinovo.numen.api.task.Schedule;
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
 * @param memory       她记忆的索引,不带正文;客户端的索引以它为准
 * @param schedules    她的主人给她定的日程;客户端面板上的那份以它为准
 * @param unreadContacts 她有几段聊天有没读的话,队列里已经等着一条指针的不算(那一段马上就读到)
 */
public record Opened(long generation, String catalog, ConversationOpened conversation, List<SeatEvent> queue,
                     List<com.dwinovo.numen.api.agent.memory.NoteBook.Header> memory,
                     List<Schedule> schedules, int unreadContacts) {

    public Opened {
        queue = List.copyOf(queue);
        memory = List.copyOf(memory);
        schedules = List.copyOf(schedules);
    }

    JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("generation", generation);
        o.addProperty("catalog", catalog);
        o.add("conversation", conversation.toJson());
        JsonArray events = new JsonArray();
        queue.forEach(event -> events.add(event.toJson()));
        o.add("queue", events);
        JsonArray index = new JsonArray();
        memory.forEach(header -> index.add(HerMemory.headerJson(header)));
        o.add("memory", index);
        o.add("schedules", HerSchedules.toJson(schedules));
        o.addProperty("unread_contacts", unreadContacts);
        return o;
    }

    static Opened fromJson(JsonObject o) {
        List<SeatEvent> events = new ArrayList<>();
        o.getAsJsonArray("queue").forEach(e -> events.add(SeatEvent.fromJson(e.getAsJsonObject())));
        List<com.dwinovo.numen.api.agent.memory.NoteBook.Header> index = new ArrayList<>();
        o.getAsJsonArray("memory").forEach(h -> index.add(HerMemory.headerOf(h.getAsJsonObject())));
        return new Opened(o.get("generation").getAsLong(), o.get("catalog").getAsString(),
                ConversationOpened.fromJson(o.getAsJsonObject("conversation")), events, index,
                HerSchedules.listFrom(o.getAsJsonArray("schedules")), o.get("unread_contacts").getAsInt());
    }
}
