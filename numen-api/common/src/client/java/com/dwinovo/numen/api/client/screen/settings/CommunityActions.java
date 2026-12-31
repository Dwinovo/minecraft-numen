package com.dwinovo.numen.api.client.screen.settings;

import com.dwinovo.numen.api.client.ClientMachines;
import com.dwinovo.numen.api.client.agent.ClientCompanions;
import com.dwinovo.numen.api.client.community.Catalog.*;
import com.dwinovo.numen.api.client.skin.FolderOpener;
import com.dwinovo.numen.api.client.ui.NumenStyle;
import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.TextClip;
import com.dwinovo.numen.api.client.ui.frame.Frame;
import com.dwinovo.numen.api.client.ui.mc.Sprites;
import com.dwinovo.numen.api.client.ui.part.PageKit;
import com.dwinovo.numen.api.data.ModLanguageData.Keys;
import com.dwinovo.numen.api.mind.LibraryDesk;
import net.minecraft.Util;
import net.minecraft.client.resources.language.I18n;

import java.util.UUID;
import java.util.function.Predicate;

/** 列表和详情共享一次安装。离开时取消尚未完成的选择和浏览器授权,不打断已开始的本地写入。 */
final class CommunityActions {
    record Action(String icon, String label, int ink, boolean primary, Runnable run) {}

    private final SettingsPage.Host host;
    private final CommunityJob selection = new CommunityJob();
    private final CommunityJob installation = new CommunityJob();
    private Predicate<Card> local;
    private UUID active;

    CommunityActions(SettingsPage.Host host) { this.host = host; }

    static String title(Kind kind) {
        return I18n.get(switch (kind) {
            case SKILL -> "numen.settings.nav.skills";
            case PERSONA -> "numen.settings.nav.persona";
            case PLUGIN -> Keys.PLUGIN_NAV;
        });
    }

    static String icon(Kind kind) {
        return switch (kind) {
            case SKILL -> Sprites.BOOK;
            case PERSONA -> Sprites.PERSONA;
            case PLUGIN -> "puzzle";
        };
    }

    static int tone(Kind kind, PanelPalette p) {
        return switch (kind) {
            case SKILL -> p.accent();
            case PERSONA -> p.waiting();
            case PLUGIN -> p.ok();
        };
    }

    void localEntries(Predicate<Card> occupied) { local = occupied; }

    void changingQuery() {
        selection.cancel();
        if (!installation.busy()) installation.cancel();
    }

    void leave() {
        changingQuery();
        if (installation.busy()) {
            var account = ClientMachines.community().account();
            if (account.authorizing()) account.cancel();
        }
    }

    boolean busy() { return selection.busy() || installation.busy(); }

    void open(Card card, boolean primary) {
        if (busy()) return;
        active = card.resourceId();
        installation.cancel();
        var api = ClientMachines.community().api();
        selection.run(() -> primary ? api.resolve(card) : api.detail(card), detail -> {
            if (primary && !detail.needsLinkChoice()) deliver(detail);
            else host.push(new CommunityDetail(host, this, detail, primary));
        });
    }

    /** 列表和详情都只对已选定的快照操作。 */
    void deliver(Detail detail) {
        if (detail.download() != null) install(detail);
        else if (!detail.needsLinkChoice()) visit(detail.links().getFirst());
    }

    void visit(Link link) {
        String open = I18n.get(Keys.COMMUNITY_LINK, link.url().getHost());
        host.confirm(link.url().toString(), open, () -> Util.getPlatform().openUri(link.url()));
    }

    private void install(Detail detail) {
        if (busy()) return;
        active = detail.card().resourceId();
        var community = ClientMachines.community();
        installation.run(() -> {
            community.installer().install(detail, community.account().download(detail));
            return detail.card().kind();
        }, kind -> ClientCompanions.library().ask(kind == Kind.SKILL ? LibraryDesk.SKILL : LibraryDesk.PERSONA));
    }

    boolean authorizing() {
        return installation.busy() && ClientMachines.community().account().authorizing();
    }

    String caption(Card card, String text) {
        return pending(card) && authorizing() ? I18n.get(Keys.COMMUNITY_PENDING) : text;
    }

    boolean pending(Card card) { return card.resourceId().equals(active) && busy(); }

    Action action(Card card, PanelPalette p, Runnable proceed) {
        var account = ClientMachines.community().account();
        if (pending(card) && authorizing())
            return new Action("x", I18n.get(Keys.GUI_SETTINGS_CANCEL), p.err(), false, account::cancel);
        if (card.kind() == Kind.PLUGIN)
            return new Action("external", I18n.get(Keys.COMMUNITY_VISIT), p.text2(), true, proceed);
        if (local.test(card))
            return new Action("check", I18n.get(Keys.COMMUNITY_LOCAL), p.ok(), false,
                    () -> host.select(card.kind() == Kind.SKILL ? SettingsWindow.SKILLS : SettingsWindow.PERSONA));
        return new Action("download", I18n.get(account.hasSession() ? Keys.COMMUNITY_INSTALL : Keys.COMMUNITY_SIGN_INSTALL),
                p.accent(), true, proceed);
    }

    /** 列表和详情共用。只打开包含冲突条目的目录,不直接打开文件或跟随条目指向的链接。 */
    int notice(Frame f, int x, int y, int w) {
        var job = selection.failed() ? selection : installation;
        if (job.failed()) {
            String message = job.message();
            var entry = job.conflict();
            if (entry == null) return PageKit.paragraph(f, x, y, w, message, f.pal().err()) + 3;

            int h = PageKit.ICON_BUTTON;
            String label = TextClip.fit(f.surface(), message, w - h - 4);
            f.text(label, x, NumenStyle.textTop(y, h), f.pal().err());
            int width = f.surface().textWidth(label);
            if (!label.equals(message)) f.tip(x, y, width, h, message);
            PageKit.iconButton(f, "install:folder", x + width + 4, y, "folder",
                    I18n.get(Keys.SKIN_OPEN_FOLDER) + " · " + entry.getFileName(),
                    () -> FolderOpener.openOrShow(entry.getParent()));
            return h;
        }
        var account = ClientMachines.community().account();
        if (active == null || account.profile() == null || !account.sessionOnly()) return 0;
        return PageKit.paragraph(f, x, y, w, I18n.get(Keys.COMMUNITY_SESSION), f.pal().text2()) + 3;
    }
}
