package com.dwinovo.numen.api.brain;

import com.dwinovo.numen.api.agent.provider.AssistantTurn;
import com.google.gson.JsonParser;

/** 模型决定消息语义;这里仅验证结构,不以关键词猜行动意图。 */
public record SharedChatReply(String reply, String action) {
    public static SharedChatReply parse(AssistantTurn turn) {
        if (!turn.toolCalls().isEmpty()) throw new IllegalArgumentException("unexpected_tools");
        var o = JsonParser.parseString(turn.content()).getAsJsonObject();
        if (!o.get("reply").isJsonPrimitive() || !o.get("reply").getAsJsonPrimitive().isString()
                || !(o.get("action").isJsonNull() || o.get("action").isJsonPrimitive()
                && o.get("action").getAsJsonPrimitive().isString())) throw new IllegalArgumentException("reply_type");
        String reply = o.get("reply").getAsString();
        String action = o.get("action").isJsonNull() ? "" : o.get("action").getAsString();
        if (reply.isBlank() || reply.length() > 4096 || action.length() > 4096)
            throw new IllegalArgumentException("reply_size");
        return new SharedChatReply(reply, action.strip());
    }
}
