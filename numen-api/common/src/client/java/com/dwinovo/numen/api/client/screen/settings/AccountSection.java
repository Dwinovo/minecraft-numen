package com.dwinovo.numen.api.client.screen.settings;

import com.dwinovo.numen.api.client.ClientMachines;
import com.dwinovo.numen.api.client.community.CommunityAccount;
import com.dwinovo.numen.api.client.ui.NumenTheme;
import com.dwinovo.numen.api.client.ui.frame.Frame;
import com.dwinovo.numen.api.client.ui.part.BrowseKit;
import com.dwinovo.numen.api.client.ui.part.PageKit;
import com.dwinovo.numen.api.client.ui.part.Scroller;
import com.dwinovo.numen.api.data.ModLanguageData.Keys;
import net.minecraft.client.resources.language.I18n;

/** 官网身份独立于游戏身份。只有打开这一页或安装时才读凭据。 */
final class AccountSection extends SectionPage {
    private final CommunityJob identity = new CommunityJob();
    private final Scroller scroll = new Scroller();
    private CommunityAccount account;
    private boolean localOnly;

    AccountSection(Host host) { super(host); }

    @Override protected void build() {}
    @Override String title() { return I18n.get(Keys.COMMUNITY_ACCOUNT); }

    @Override public void shown() {
        account = ClientMachines.community().account();
        if (!identity.busy() && account.profile() == null) {
            localOnly = false;
            identity.run(account::restore);
        }
    }

    @Override public void hidden() {
        if (identity.busy() && account.authorizing()) account.cancel();
    }

    @Override protected void drawContent(Frame f, NumenTheme.Colors colors, int mx, int my) {
        var profile = account.profile();
        var pal = f.pal();
        int center = x + w / 2;
        int top = scroll(f, scroll, y + h) + Math.max(0, (contentH() - 108) / 2);
        BrowseKit.badge(f, center - 18, top, 36, "person", pal.accent(), true);
        if (profile != null) f.surface().roundRect(center + 8, top + 27, 9, 9, 4.5f, pal.ok(), pal.solid(), 1.5f);
        String label = profile == null ? I18n.get(Keys.COMMUNITY_GUEST) : profile.label();
        String site = ClientMachines.community().api().host();
        boolean pending = account.authorizing();
        String caption = pending ? I18n.get(Keys.COMMUNITY_PENDING)
                : profile == null || label.equals(profile.username()) ? site : "@" + profile.username() + " · " + site;
        BrowseKit.centered(f, bodyX(), top + 42, bodyW(), 13, "§l" + label, pal.text());
        BrowseKit.centered(f, bodyX(), top + 56, bodyW(), 12, caption, pal.text2());
        int by = top + 78;
        if (identity.busy() && !pending) {
            BrowseKit.spinner(f, center - 6, by + 4, 12);
        } else if (pending || account.hasSession()) {
            String action = I18n.get(pending ? Keys.GUI_SETTINGS_CANCEL : Keys.COMMUNITY_SIGN_OUT);
            int bw = PageKit.buttonWidth(f, null, action) + 12;
            PageKit.button(f, "account:exit", center - bw / 2, by, bw, 20, null, action,
                    pending ? account::cancel : () -> host.confirm(I18n.get(Keys.COMMUNITY_CONFIRM), action,
                            () -> identity.run(account::logout, confirmed -> localOnly = !confirmed)));
        } else {
            String login = I18n.get(Keys.COMMUNITY_SIGN_IN);
            int bw = PageKit.buttonWidth(f, null, login) + 14;
            PageKit.primary(f, "account:login", center - bw / 2, by, bw, 20, login, true, () -> {
                localOnly = false;
                identity.run(account::login);
            });
        }
        String message = identity.failed() ? identity.message() : localOnly ? I18n.get(Keys.COMMUNITY_LOCAL_ONLY)
                : profile != null && account.sessionOnly() ? I18n.get(Keys.COMMUNITY_SESSION) : "";
        int bottom = by + 27;
        if (!message.isEmpty()) {
            int ink = identity.failed() ? pal.err() : pal.text2();
            if (f.surface().textWidth(message) <= bodyW()) {
                BrowseKit.centered(f, bodyX(), bottom, bodyW(), 12, message, ink);
                bottom += 12;
            } else bottom += PageKit.paragraph(f, bodyX(), bottom, bodyW(), message, ink);
        }
        scroll.end(f, bottom + PAD_TOP);
    }
}
