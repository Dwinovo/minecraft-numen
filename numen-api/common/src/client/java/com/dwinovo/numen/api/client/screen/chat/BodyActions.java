package com.dwinovo.numen.api.client.screen.chat;

import com.dwinovo.numen.api.client.agent.NumenRoster;
import com.dwinovo.numen.api.entity.SummonSetup;
import com.dwinovo.numen.api.network.NumenNetwork;
import com.dwinovo.numen.api.network.payload.BackpackRequestPayload;
import com.dwinovo.numen.api.network.payload.OfflineRequestPayload;
import com.dwinovo.numen.api.network.payload.SummonRequestPayload;

import java.util.UUID;

/** 主人在面板上对她的身体做的事:都是向服务端提一个请求,成没成看服务端随后推来的名册与界面。 */
final class BodyActions {

    private BodyActions() {}

    /** 让她下线:服务端把她像真玩家那样登出,背包与位置随存档留着;名册与对话都不变。 */
    static void offline(UUID her) {
        NumenNetwork.sendToServer(new OfflineRequestPayload(her));
    }

    /** 让留在外面的她上线:就是按她的名字再召唤一次,服务端把她带回她下线时的位置。 */
    static void online(UUID her) {
        String name = NumenRoster.instance().name(her);
        if (name != null) {
            NumenNetwork.sendToServer(new SummonRequestPayload(name, SummonSetup.NONE));
        }
    }

    /** 翻开她的背包:服务端验过之后为这位玩家开一个容器,界面随那一包换上。 */
    static void backpack(UUID her) {
        NumenNetwork.sendToServer(new BackpackRequestPayload(her));
    }
}
