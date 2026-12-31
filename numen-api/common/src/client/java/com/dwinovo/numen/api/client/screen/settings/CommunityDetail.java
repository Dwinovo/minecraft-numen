package com.dwinovo.numen.api.client.screen.settings;

import com.dwinovo.numen.api.client.community.Catalog.*;
import com.dwinovo.numen.api.client.ui.NumenStyle;
import com.dwinovo.numen.api.client.ui.RowPlace;
import com.dwinovo.numen.api.client.ui.TextClip;
import com.dwinovo.numen.api.client.ui.frame.Frame;
import com.dwinovo.numen.api.client.ui.part.BrowseKit;
import com.dwinovo.numen.api.client.ui.part.PageKit;
import com.dwinovo.numen.api.client.ui.part.Scroller;
import com.dwinovo.numen.api.data.ModLanguageData.Keys;
import net.minecraft.Util;
import net.minecraft.client.resources.language.I18n;

import java.util.ArrayList;
import java.util.List;

/** 保留资源身份和主操作,只滚动当前页签。 */
final class CommunityDetail extends SettingsPage {
    private final CommunityActions actions;
    private final Detail detail;
    private final Card card;
    private final List<String> tabs = new ArrayList<>();
    private Scroller scroll = new Scroller();
    private int selected;

    CommunityDetail(Host host, CommunityActions actions, Detail detail, boolean showLinks) {
        super(host);
        this.actions = actions;
        this.detail = detail;
        card = detail.card();
        tabs.add(Keys.COMMUNITY_ABOUT);
        if (!detail.notes().isBlank()) tabs.add(Keys.COMMUNITY_NOTES);
        if (detail.download() != null) tabs.add(Keys.COMMUNITY_FILES);
        if (detail.needsLinkChoice()) {
            if (showLinks) selected = tabs.size();
            tabs.add(Keys.COMMUNITY_VISIT);
        }
    }

    @Override protected void build() {}
    @Override public void hidden() { actions.leave(); }

    @Override LibraryListPanel.HeaderAction headerAction() {
        return new LibraryListPanel.HeaderAction("external", I18n.get(Keys.COMMUNITY_OPEN),
                () -> Util.getPlatform().openUri(card.webUrl()));
    }

    private void select(int index) {
        selected = index;
        scroll = new Scroller();
    }

    @Override protected void draw(Frame f) {
        PageKit.phead(f, x, y, w, I18n.get(Keys.COMMUNITY_TITLE), CommunityActions.title(card.kind()), host::pop);
        int left = bodyX(), width = bodyW(), top = bodyTop();
        var p = f.pal();
        BrowseKit.badge(f, left, top, 32, CommunityActions.icon(card.kind()), CommunityActions.tone(card.kind(), p), false);
        int room = width - 46 - primary(f, top + 6);
        String title = "§l" + card.title();
        String author = actions.caption(card, card.author() + " · " + card.version());
        f.text(TextClip.fit(f.surface(), title, room), left + 40, NumenStyle.textTop(top + 2, 13), p.text());
        f.text(TextClip.fit(f.surface(), author, room), left + 40, NumenStyle.textTop(top + 16, 13), p.text2());
        String label = card.fileName() == null ? card.name() : card.fileName();
        int offset = f.surface().textWidth(title) + 6;
        if (room - offset >= f.surface().textWidth(label))
            f.text(label, left + 40 + offset, NumenStyle.textTop(top + 2, 13), p.text2());
        f.tip(left + 40, top, room, 32, card.title() + " · " + label + " · " + author);

        int cy = top + 36;
        cy += actions.notice(f, left, cy, width);
        if (tabs.size() > 1) {
            f.surface().roundRect(left, cy + 22 - f.hairline(), width, f.hairline(), 0, p.hair(), 0, 0);
            BrowseKit.tabs(f, "detail", left - 6, cy, width, 22, tabs.stream().map(I18n::get).toList(),
                    selected, this::select);
            cy += 22;
        }
        cy = scroll.begin(f, x, cy, w, Math.max(1, y + h - cy)) + PAD_TOP;
        cy = switch (tabs.get(selected)) {
            case Keys.COMMUNITY_FILES -> files(f, cy);
            case Keys.COMMUNITY_VISIT -> links(f, cy);
            case Keys.COMMUNITY_NOTES -> cy + PageKit.paragraph(f, left, cy, width, detail.notes(), p.text());
            default -> overview(f, cy);
        };
        scroll.end(f, cy + PAD_TOP);
    }

    private int primary(Frame f, int top) {
        if (detail.needsLinkChoice()) return 0;
        var action = actions.action(card, f.pal(), () -> actions.deliver(detail));
        boolean busy = actions.busy() && !actions.authorizing();
        String label = busy ? I18n.get(Keys.COMMUNITY_INSTALLING)
                : detail.links().size() == 1 ? detail.links().getFirst().url().getHost() : action.label();
        label = TextClip.fit(f.surface(), label, bodyW() / 2 - 20);
        int bw = PageKit.buttonWidth(f, action.primary() ? null : action.icon(), label) + 5;
        int bx = bodyX() + bodyW() - bw;
        if (!action.primary()) {
            PageKit.button(f, "detail:local", bx, top, bw, 20, action.icon(), label, action.run());
        } else {
            PageKit.primary(f, "detail:primary", bx, top, bw, 20, label, !busy, action.run());
        }
        return bw;
    }

    private int overview(Frame f, int cy) {
        int left = bodyX();
        var p = f.pal();
        cy += PageKit.paragraph(f, left, cy, bodyW(), card.summary(), p.text()) + 9;
        String downloads = Long.toString(card.downloadCount());
        f.icon("download", left, cy, 10, p.text2(), 0);
        f.text(downloads, left + 14, NumenStyle.textTop(cy, 10), p.text2());
        int heart = left + 26 + f.surface().textWidth(downloads);
        f.icon("heart", heart, cy, 10, p.text2(), 0);
        f.text(Long.toString(card.likeCount()), heart + 14, NumenStyle.textTop(cy, 10), p.text2());
        String license = detail.license();
        int lw = f.surface().textWidth(license);
        if (heart + 24 + f.surface().textWidth(Long.toString(card.likeCount())) + lw > left + bodyW()) {
            cy += 16;
            cy += PageKit.paragraph(f, left, cy, bodyW(), license, p.text2());
        } else {
            f.text(license, left + bodyW() - lw, NumenStyle.textTop(cy, 10), p.text2());
            f.tip(left + bodyW() - lw, cy, lw, 10, I18n.get(Keys.COMMUNITY_LICENSE));
        }
        return cy + 10;
    }

    private int links(Frame f, int cy) {
        int start = cy;
        for (int i = 0; i < detail.links().size(); i++) {
            Link link = detail.links().get(i);
            cy += PageKit.navRow(f, "link:" + i, bodyX(), cy, bodyW(), "external", link.url().getHost(),
                    null, null, true, RowPlace.of(i, detail.links().size()), () -> actions.visit(link));
        }
        PageKit.groupFrame(f, bodyX(), start, bodyW(), cy - start);
        return cy;
    }

    private int files(Frame f, int cy) {
        var download = detail.download();
        if (card.kind() == Kind.PERSONA)
            return cy + BrowseKit.file(f, bodyX(), cy, bodyW(), "", card.fileName(), download.size());
        String folder = "";
        for (var file : download.files()) {
            int split = file.path().lastIndexOf('/') + 1;
            String parent = download.archiveRoot() + file.path().substring(0, split);
            if (!parent.equals(folder)) {
                folder = parent;
                cy += BrowseKit.folder(f, bodyX(), cy, bodyW(), folder);
            }
            cy += BrowseKit.file(f, bodyX(), cy, bodyW(), folder, file.path().substring(split), file.size());
        }
        return cy;
    }
}
