package com.dwinovo.numen.api.task;

import com.dwinovo.numen.api.agent.inbox.EventTypes;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.event.NumenEvents;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 一条本能放开身体时的账:一次独占一条 {@code reflex} 事件,不急(身体已经自己应对过了,她下次调模型时知情就够)。
 * 属性 {@code reflex}、{@code since}(和 {@link BodyHold#since()} 同一刻)、{@code seconds}(独占了多久)、她死在这一场里时的
 * {@code died},以及给主人看的那一行({@code icon} 与 {@link ActivityAttrs});事件正文只写属性里没有的:谁、结果、她现在的血量。
 * 属性在这里写({@link #finished}),主人这一侧也在这里读回({@link #read})。
 */
public final class ReflexAccount {

    private static final String REFLEX = "reflex";
    private static final String SINCE = "since";
    private static final String SECONDS = "seconds";
    private static final String DIED = "died";
    private static final String ICON = "icon";

    private ReflexAccount() {}

    /**
     * 主人这一侧读到的一份账。
     *
     * @param since   这次独占开始的游戏刻:同一场的 {@link BodyHold} 与它的账凭这个值认作同一行
     * @param seconds 独占了多久
     * @param icon    这一行前面的图标名
     * @param shown   结果,给主人看的一句
     * @param died    她死在这一场里
     */
    public record Told(String reflex, long since, long seconds, String icon, Activity shown, boolean died) {}

    /**
     * @param held    这次独占的 {@link BodyHold}
     * @param icon    对话里这一行前面的图标名(引擎图标集里的一枚)
     * @param result  结果,给主人看的一句
     * @param outcome 结果,给模型的一句英文;她还活着时后面接上血量
     */
    public static void finished(NumenPlayer companion, BodyHold held, String icon, Activity result, String outcome) {
        long now = companion.level().getGameTime();
        boolean died = companion.isDeadOrDying();
        Map<String, String> attrs = new LinkedHashMap<>();
        attrs.put(REFLEX, held.reflex());
        attrs.put(SINCE, String.valueOf(held.since()));
        attrs.put(SECONDS, String.valueOf(Math.round((now - held.since()) / 20.0)));
        if (died) {
            attrs.put(DIED, "true");
        }
        attrs.put(ICON, icon);
        ActivityAttrs.put(attrs, result);
        String text = died ? outcome
                : outcome + " You are at " + Math.round(companion.getHealth()) + "/"
                        + Math.round(companion.getMaxHealth()) + " HP.";
        NumenEvents.emit(companion, EventTypes.REFLEX, attrs, text, false);
    }

    /** 一段文字(交给模型的一条消息、排着的一个条目)里写着的账,按先后。 */
    public static List<Told> in(String text) {
        return NumenEvents.attributesOf(text, EventTypes.REFLEX).stream().map(ReflexAccount::read).filter(Objects::nonNull).toList();
    }

    /**
     * 从一条 {@code reflex} 事件的属性读回一份账;不是一份账是 null:本能报的险情没有给主人看的那一行,
     * 而读的那段文字里也有人打的字(主人的话原样在里面),长得像却缺项、数字不是数字的不认。
     */
    public static Told read(Map<String, String> attrs) {
        Activity shown = ActivityAttrs.read(attrs);
        String since = attrs.get(SINCE);
        String seconds = attrs.get(SECONDS);
        String icon = attrs.get(ICON);
        if (shown == null || icon == null || since == null || seconds == null
                || !since.matches("\\d{1,18}") || !seconds.matches("\\d{1,18}")) {
            return null;
        }
        return new Told(attrs.get(REFLEX), Long.parseLong(since), Long.parseLong(seconds), icon, shown, attrs.containsKey(DIED));
    }
}
