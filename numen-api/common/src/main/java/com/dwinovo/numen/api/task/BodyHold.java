package com.dwinovo.numen.api.task;

import com.google.gson.JsonObject;

/**
 * 一条本能此刻正独占着身体:同一份快照说给两个读者,模型读 {@code sentence},主人读 {@code activity}。
 * 状态包带着它({@code NumenStatePayload}),所以字段里不能有每刻都在变的东西。
 *
 * @param reflex   本能在名册里的登记名
 * @param sentence 给模型的一句英文:身体此刻在自己做什么
 * @param activity 给主人看的一句(语言键 + 现场的词)
 * @param since    这次独占开始的游戏刻;收场的账用同一个值({@code ReflexAccount})
 */
public record BodyHold(String reflex, String sentence, Activity activity, long since) {

    private static final String REFLEX = "reflex";
    private static final String SINCE = "since";

    /**
     * 一次独占记进她的记录的那一行({@code Rows.BODY_HELD})的字段:哪条本能、开始的游戏刻。这一行只定这件事在对话流里的位置;
     * 在做什么读此刻的独占,做成了什么读它的账({@link ReflexAccount}),都凭开始的那一刻认。
     */
    public static JsonObject mark(String reflex, long since) {
        JsonObject fields = new JsonObject();
        fields.addProperty(REFLEX, reflex);
        fields.addProperty(SINCE, since);
        return fields;
    }

    /** 读回 {@link #mark} 记下的开始的游戏刻。 */
    public static long markedSince(JsonObject fields) {
        return fields.get(SINCE).getAsLong();
    }
}
