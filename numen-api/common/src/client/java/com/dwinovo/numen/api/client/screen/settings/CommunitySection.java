package com.dwinovo.numen.api.client.screen.settings;

import com.dwinovo.numen.api.client.ClientMachines;
import com.dwinovo.numen.api.client.community.Catalog.*;
import com.dwinovo.numen.api.client.community.CommunityApi;
import com.dwinovo.numen.api.client.ui.KeyCodes;
import com.dwinovo.numen.api.client.ui.NumenTheme;
import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.frame.Frame;
import com.dwinovo.numen.api.client.ui.mc.McTextInput;
import com.dwinovo.numen.api.client.ui.mc.Sprites;
import com.dwinovo.numen.api.client.ui.part.BrowseKit;
import com.dwinovo.numen.api.client.ui.part.PageKit;
import com.dwinovo.numen.api.client.ui.part.Scroller;
import com.dwinovo.numen.api.client.ui.widget.Dropdown;
import com.dwinovo.numen.api.client.ui.widget.TextField;
import com.dwinovo.numen.api.client.ui.widget.UiRoot;
import com.dwinovo.numen.api.data.ModLanguageData.Keys;
import net.minecraft.client.resources.language.I18n;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

/** 公开目录。查询、当前页和滚动位置归列表,从详情退回来无需再次联网。 */
final class CommunitySection extends SectionPage {
    private record Listing(Page page, Predicate<Card> local) {}

    private static final int HEIGHT = 18;
    private static final int TAB_H = 21;
    private static final int DEBOUNCE_MS = 300;
    private final UiRoot ui = new UiRoot();
    private final CommunityJob listing = new CommunityJob();
    private final CommunityActions actions;
    private final Map<UUID, Integer> seen = new HashMap<>();
    private Scroller scroll = new Scroller();
    private String input = "";
    private long searchAt;
    private Kind kind;
    private Sort sort = Sort.RECENT;
    private int page = 1;
    private Page result;
    private TextField search;
    private List<String> kinds;
    private boolean separateTabs;
    private int fieldWidth, tabsX, tabsWidth;

    CommunitySection(Host host) {
        super(host);
        actions = new CommunityActions(host);
        ui.setInputFactory(McTextInput.factory());
    }

    @Override String title() { return I18n.get(Keys.COMMUNITY_TITLE); }
    @Override void entered() { result = null; }

    @Override public void shown() {
        if (result == null) load(page);
    }

    @Override public void hidden() {
        listing.cancel();
        actions.leave();
        if (searchAt != 0) {
            result = null;
            page = 1;
            searchAt = 0;
        }
    }

    @Override LibraryListPanel.HeaderAction headerAction() {
        if (actions.busy()) return null;
        return new LibraryListPanel.HeaderAction(Sprites.REFRESH, I18n.get("selectServer.refresh"),
                () -> load(searchAt == 0 ? page : 1));
    }

    private void load(int number) {
        actions.changingQuery();
        searchAt = 0;
        page = number;
        result = null;
        scroll = new Scroller();
        Kind filter = kind;
        Sort sorting = sort;
        String query = input.strip();
        var community = ClientMachines.community();
        listing.run(() -> {
            Page response = community.api().list(filter, query, sorting, number);
            return new Listing(response, community.installer().localEntries(response.items()));
        }, loaded -> {
            actions.localEntries(loaded.local());
            Page response = loaded.page();
            seen.values().removeIf(p -> p >= number);
            List<Card> items = response.items().stream()
                    .filter(card -> seen.putIfAbsent(card.resourceId(), number) == null).toList();
            result = new Page(items, number, response.pageSize(), response.total(), response.hasMore());
        });
    }

    private void clearSearch() {
        search.setValue("");
        input = "";
        ui.requestFocus(search);
        load(1);
    }

    @Override protected void build() {
        ui.clear();
        ui.setViewport(viewport());
        kinds = List.of(I18n.get(Keys.COMMUNITY_ALL), CommunityActions.title(Kind.SKILL),
                CommunityActions.title(Kind.PERSONA), CommunityActions.title(Kind.PLUGIN));
        int start = bodyX() + host.font().width("§l" + title()) + 12;
        int available = x + w - 48 - start;
        separateTabs = kinds.stream().mapToInt(host.font()::width).sum() + 8 * kinds.size() > available;
        tabsX = separateTabs ? bodyX() : start;
        tabsWidth = separateTabs ? bodyW() : available;
        int top = bodyTop() + (separateTabs ? TAB_H : 0);
        var sorts = List.of(I18n.get(Keys.COMMUNITY_RECENT), I18n.get(Keys.COMMUNITY_DOWNLOADS),
                I18n.get(Keys.COMMUNITY_LIKES));
        int sortWidth = Math.min(bodyW() / 2, sorts.stream().mapToInt(host.font()::width).max().orElseThrow() + 23);
        fieldWidth = bodyW() - sortWidth - 6;
        search = ui.add(new TextField(input, value -> {
            input = value;
            searchAt = clock() + DEBOUNCE_MS;
        }).bare(true).placeholder(I18n.get(Keys.RAIL_SEARCH)));
        search.setBounds(bodyX() + HEIGHT, top, Math.max(1, fieldWidth - 2 * HEIGHT), HEIGHT);
        var order = ui.add(new Dropdown(sorts, sort.ordinal(), i -> {
            sort = Sort.values()[i];
            load(1);
        }));
        order.setBounds(bodyX() + bodyW() - sortWidth, top, sortWidth, HEIGHT);
    }

    @Override protected void drawContent(Frame f, NumenTheme.Colors colors, int mx, int my) {
        if (searchAt != 0 && clock() >= searchAt) load(1);
        int left = bodyX(), top = search.y();
        BrowseKit.tabs(f, "types", tabsX, separateTabs ? y + PageKit.HEAD_H : y,
                tabsWidth, separateTabs ? TAB_H : PageKit.HEAD_H, kinds,
                kind == null ? 0 : kind.ordinal() + 1, i -> {
                    kind = i == 0 ? null : Kind.values()[i - 1];
                    load(1);
                });

        PageKit.fieldBox(f, "search", left, top, fieldWidth, HEIGHT, search.isFocused());
        f.icon("search", left + 4, top + 4, 10, search.isFocused() ? f.pal().accent() : f.pal().text2(), 0);
        f.hit(left, top, fieldWidth, HEIGHT, () -> ui.requestFocus(search));
        if (!input.isEmpty()) PageKit.iconButton(f, "search:clear", left + fieldWidth - HEIGHT, top, "x",
                I18n.get(Keys.COMMUNITY_CLEAR), this::clearSearch);
        ui.renderContent(f.surface(), colors, mx, my, clock());
        int bottom = result != null && (result.hasMore() || page > 1) ? pagination(f) : y + h - 5;
        int listTop = top + HEIGHT + 4;
        listTop += actions.notice(f, left, listTop, bodyW());
        if (listing.busy()) {
            int sy = (listTop + bottom) / 2 - 7;
            BrowseKit.spinner(f, x + w / 2 - 7, sy, 14);
            f.tip(x + w / 2 - 7, sy, 14, 14, I18n.get(Keys.COMMUNITY_LOADING));
        } else if (listing.failed() || result == null || result.items().isEmpty()) {
            empty(f, listTop, bottom);
        } else {
            int cy = scroll.begin(f, x, listTop, w, Math.max(1, bottom - listTop));
            int index = 0;
            for (Card card : result.items()) {
                if (cy + BrowseKit.ROW_H > listTop && cy < bottom) row(f, card, cy, index);
                cy += BrowseKit.ROW_H;
                index++;
            }
            scroll.end(f, cy);
        }
        ui.renderOverlayLayer(f.surface(), colors, mx, my, clock());
    }

    private void row(Frame f, Card card, int cy, int index) {
        var p = f.pal();
        String key = "catalog:" + index;
        boolean enabled = !actions.busy() && !ui.hasOverlay() && searchAt == 0;
        BrowseKit.row(f, key, bodyX(), cy, bodyW(), CommunityActions.icon(card.kind()),
                CommunityActions.tone(card.kind(), p), card.title(), card.author(), actions.caption(card, card.summary()), index > 0,
                enabled ? () -> actions.open(card, false) : null);
        int bx = bodyX() + bodyW() - BrowseKit.ACTION;
        int by = cy + (BrowseKit.ROW_H - BrowseKit.ACTION) / 2;
        var action = actions.action(card, p, () -> actions.open(card, true));
        if (actions.pending(card) && !actions.authorizing()) {
            BrowseKit.spinner(f, bx + 4, by + 4, 13);
        } else {
            boolean live = enabled || actions.pending(card);
            String tip = card.fileName() == null ? action.label() : action.label() + " · " + card.fileName();
            BrowseKit.action(f, key + ":action", bx, by, action.icon(),
                    live ? action.ink() : PanelPalette.fade(p.text2(), .55f), tip, live ? action.run() : null);
        }
    }

    private int pagination(Frame f) {
        int top = y + h - 26;
        int pages = 1 + Math.max(0, result.total() - 1) / result.pageSize();
        String count = I18n.get(Keys.COMMUNITY_PAGE, page, pages);
        int center = x + w / 2, gap = f.surface().textWidth(count) / 2 + 6;
        f.surface().roundRect(x, top, w, f.hairline(), 0, f.pal().hair(), 0, 0);
        BrowseKit.centered(f, x, top, w, 26, count, f.pal().text2());
        if (page > 1) PageKit.iconButton(f, "prev", center - gap - PageKit.ICON_BUTTON, top + 4, "left",
                I18n.get(Keys.COMMUNITY_PREV), () -> load(page - 1));
        if (result.hasMore() && page < CommunityApi.MAX_PAGE) PageKit.iconButton(f, "next", center + gap, top + 4, "right",
                I18n.get(Keys.COMMUNITY_NEXT), () -> load(page + 1));
        return top;
    }

    private void empty(Frame f, int top, int bottom) {
        boolean failed = listing.failed();
        int cy = Math.max(top, (top + bottom) / 2 - 28);
        BrowseKit.badge(f, x + w / 2 - 11, cy, 22, failed ? "refresh" : "search", f.pal().text2(), true);
        String message = failed ? listing.message() : I18n.get(Keys.COMMUNITY_EMPTY);
        BrowseKit.centered(f, bodyX(), cy + 25, bodyW(), 13, message, failed ? f.pal().err() : f.pal().text2());
        if (!failed && kind == null && input.isEmpty()) return;
        String label = I18n.get(failed ? Keys.COMMUNITY_RETRY : Keys.COMMUNITY_RESET);
        int bw = PageKit.buttonWidth(f, null, label);
        PageKit.button(f, "retry", x + (w - bw) / 2, cy + 42, bw, HEIGHT, null, label, () -> {
            if (failed) load(page);
            else {
                kind = null;
                clearSearch();
            }
        });
    }

    @Override public boolean mouseClicked(double mx, double my, int button) {
        return built() && button == 0 && ui.mouseClicked(mx, my, button);
    }

    @Override public boolean mouseScrolled(double mx, double my, double amount) {
        return built() && ui.mouseScrolled(mx, my, amount);
    }

    @Override public boolean keyPressed(int key, int modifiers) {
        if (!built()) return false;
        if (search.isFocused() && (key == KeyCodes.ENTER || key == KeyCodes.KP_ENTER)) {
            load(1);
            return true;
        }
        return ui.keyPressed(key, modifiers);
    }

    @Override public boolean charTyped(char ch) { return built() && ui.charTyped(ch); }

    @Override public boolean back() {
        if (!built()) return false;
        if (ui.hasOverlay()) return ui.keyPressed(KeyCodes.ESCAPE, 0);
        if (!search.isFocused()) return false;
        if (!input.isEmpty()) clearSearch();
        else ui.requestFocus(null);
        return true;
    }
}
