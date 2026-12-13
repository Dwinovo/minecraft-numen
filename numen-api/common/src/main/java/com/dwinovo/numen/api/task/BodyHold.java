package com.dwinovo.numen.api.task;

/**
 * 一条本能此刻正独占着身体:同一份快照说给两个读者,模型读 {@code sentence},主人读 {@code activity}。
 * 状态包带着它({@code NumenStatePayload}),所以字段里不能有每刻都在变的东西。
 *
 * @param reflex   本能在名册里的登记名
 * @param sentence 给模型的一句英文:身体此刻在自己做什么
 * @param activity 给主人看的一句(语言键 + 现场的词)
 * @param since    这次独占开始的游戏刻;收场的账用同一个值({@code ReflexAccount})
 */
public record BodyHold(String reflex, String sentence, Activity activity, long since) {}
