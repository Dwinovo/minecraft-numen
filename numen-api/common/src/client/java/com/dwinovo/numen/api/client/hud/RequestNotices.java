package com.dwinovo.numen.api.client.hud;

import com.dwinovo.numen.api.client.agent.ClientContacts;
import com.dwinovo.numen.api.client.agent.ContactData.Request;
import com.dwinovo.numen.api.client.screen.chat.RequestsView;
import com.dwinovo.numen.api.client.ui.NumenToasts;
import com.dwinovo.numen.api.data.ModLanguageData.Keys;
import net.minecraft.client.resources.language.I18n;

import java.util.HashSet;
import java.util.Set;

/**
 * 有申请等这位玩家点头时,在 HUD 上说一句——面板关着他也看得到(邀请、加联系人都是别人发起的,他不会自己去翻)。
 * 刚连上时已经在等的,合成一句说有几条;之后每来一条说一句是哪件事。答复在面板的申请页上。
 */
public final class RequestNotices {

    private final ClientContacts contacts;
    /** 已经说过的申请;第一份名单到之前是 null。 */
    private Set<String> told;

    private RequestNotices(ClientContacts contacts) {
        this.contacts = contacts;
    }

    /** 盯着这份镜像;它没了(断线)也就不再有动静。 */
    public static void watch(ClientContacts contacts) {
        RequestNotices notices = new RequestNotices(contacts);
        contacts.onChange(notices::check);
    }

    private void check() {
        if (!contacts.requestsLoaded()) return;
        Set<String> waiting = new HashSet<>();
        for (Request request : contacts.awaiting()) waiting.add(request.id());
        if (told == null) {
            if (!waiting.isEmpty()) {
                NumenHudToasts.push(NumenToasts.Severity.INFO, I18n.get(Keys.CONTACTS_REQUESTS_PENDING, waiting.size()));
            }
        } else {
            for (Request request : contacts.awaiting()) {
                if (!told.contains(request.id())) {
                    NumenHudToasts.push(NumenToasts.Severity.INFO,
                            I18n.get(Keys.CONTACTS_REQUEST_ARRIVED, RequestsView.title(contacts, request)));
                }
            }
        }
        told = waiting;
    }
}
