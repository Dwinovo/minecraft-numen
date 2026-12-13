package com.dwinovo.numen.api.task;

import com.dwinovo.numen.api.agent.inbox.EventTypes;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.event.NumenEvents;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 一条本能放开身体时的账:一次独占一条 {@code reflex} 事件,不急(身体已经自己应对过了,她下次调模型时知情就够)。
 * 属性 {@code reflex}、{@code since}(和 {@link BodyHold#since()} 同一刻)、{@code seconds}(独占了多久),
 * 以及给主人看的一句({@link ActivityAttrs});事件正文只写属性里没有的:谁、结果、她现在的血量。
 */
public final class ReflexAccount {

    private ReflexAccount() {}

    /**
     * @param held    这次独占的 {@link BodyHold}
     * @param result  结果,给主人看的一句
     * @param outcome 结果,给模型的一句英文;她还活着时后面接上血量
     */
    public static void finished(NumenPlayer companion, BodyHold held, Activity result, String outcome) {
        long now = companion.level().getGameTime();
        Map<String, String> attrs = new LinkedHashMap<>();
        attrs.put("reflex", held.reflex());
        attrs.put("since", String.valueOf(held.since()));
        attrs.put("seconds", String.valueOf(Math.round((now - held.since()) / 20.0)));
        ActivityAttrs.put(attrs, result);
        String text = companion.isDeadOrDying() ? outcome
                : outcome + " You are at " + Math.round(companion.getHealth()) + "/"
                        + Math.round(companion.getMaxHealth()) + " HP.";
        NumenEvents.emit(companion, EventTypes.REFLEX, attrs, text, false);
    }
}
