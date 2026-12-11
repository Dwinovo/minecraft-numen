package com.dwinovo.numen.api.mind;

import com.google.gson.JsonObject;

/**
 * 她这一轮是被什么叫醒的,界面要读的一件事:主人的话、联系人的一条消息(哪段聊天、谁说的)、或世界上的事。大脑在消化叫醒她的那几条队列条目时定下
 * (服务端对"这一轮的来历"另有一份,它管发消息的接力数与告诉聊天里的人"她在忙",两边用同一条规则选条目:离开队列的条目里第一条会叫醒她的)。
 *
 * @param chat   联系人的消息时,那段聊天的名字;别的是 null
 * @param author 联系人的消息时,说那句话的人的名字(不知道是空串);别的是 null
 */
public record TurnOrigin(Kind kind, String chat, String author) {

    public enum Kind {
        OWNER,
        MESSAGE,
        WORLD
    }

    public static TurnOrigin owner() {
        return new TurnOrigin(Kind.OWNER, null, null);
    }

    public static TurnOrigin message(String chat, String author) {
        return new TurnOrigin(Kind.MESSAGE, chat, author);
    }

    public static TurnOrigin world() {
        return new TurnOrigin(Kind.WORLD, null, null);
    }

    public JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("kind", kind.name());
        if (chat != null) {
            o.addProperty("chat", chat);
        }
        if (author != null) {
            o.addProperty("author", author);
        }
        return o;
    }

    public static TurnOrigin fromJson(JsonObject o) {
        return new TurnOrigin(Kind.valueOf(o.get("kind").getAsString()),
                o.has("chat") ? o.get("chat").getAsString() : null, o.has("author") ? o.get("author").getAsString() : null);
    }
}
