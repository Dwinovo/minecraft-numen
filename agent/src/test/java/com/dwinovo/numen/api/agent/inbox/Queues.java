package com.dwinovo.numen.api.agent.inbox;

import com.google.gson.JsonObject;

/** 测试里往队列里放一条:像服务端那样给它盖上下一个编号再交给队列。 */
final class Queues {

    private Queues() {}

    static boolean push(EventQueue q, String type, String text, long now, boolean urgent) {
        return push(q, type, text, now, urgent, null, null);
    }

    static boolean push(EventQueue q, String type, String text, long now, boolean urgent, JsonObject result) {
        return push(q, type, text, now, urgent, result, null);
    }

    static boolean push(EventQueue q, String type, String text, long now, boolean urgent, JsonObject result, String speaker) {
        long next = q.entries().stream().mapToLong(EventQueue.Entry::seq).max().orElse(0L) + 1;
        return q.accept(new EventQueue.Entry(type, text, now, urgent, result, next, speaker));
    }
}
