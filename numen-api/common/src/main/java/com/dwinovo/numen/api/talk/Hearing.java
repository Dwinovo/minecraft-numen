package com.dwinovo.numen.api.talk;

import com.dwinovo.numen.api.agent.inbox.EventQueue;
import com.dwinovo.numen.api.agent.inbox.EventTypes;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.sdk.EntityLabel;
import com.dwinovo.numen.api.seat.ServerSeats;

import java.util.UUID;

/**
 * 原版私信({@code /msg}、{@code /tell}、{@code /w})怎么到她的座位:服务端收到,<b>只在这一处</b>造成事件、送进主人的座位
 * ({@link ServerSeats#hear}、{@link ServerSeats#tell}),她的大脑在主人的客户端上。她主人的私信就是主人的话,和面板里说的是同一种队列条目,
 * 她的回话与别的话一样只有一条路(她直接说出口的话经 {@code say} 回到主人的聊天栏);别的人的私信是旁听
 * ({@link EventTypes#TALK},捎带投递,不叫醒)。
 *
 * <p>线程:服务端主线程。
 */
public final class Hearing {

    private Hearing() {}

    /**
     * 原版 {@code /msg}(与 {@code /tell}、{@code /w})发给她的话。她是真玩家,私聊的包到她的"客户端"({@code FakeClient})。
     * 不读公屏:公屏上提到她不是跟她说话。
     *
     * @param sender     发话的玩家
     * @param senderName 发话的人此刻显示的名字
     */
    public static void whisper(NumenPlayer companion, UUID sender, String senderName, String text) {
        if (text == null || text.isBlank()) {
            return;
        }
        String who = EntityLabel.shown(sender, senderName);
        if (companion.isOwnedByPlayer(sender)) {
            ServerSeats.hear(companion.getUUID(),
                    EventQueue.said(text, ServerSeats.dayTime(), who, null, System.currentTimeMillis()));
        } else {
            // 旁听到的那一行:[谁 → 她] 说了什么;事件的壳由投递口盖
            ServerSeats.tell(companion.getUUID(), EventTypes.TALK, "[" + who + " → " + companion.getName().getString() + "] " + text);
        }
    }
}
