package com.dwinovo.numen.api.client.screen.chat;

import com.dwinovo.numen.api.agent.catalog.ThinkingLevel;
import com.dwinovo.numen.api.agent.conversation.Conversation;
import com.dwinovo.numen.api.agent.llm.ProviderLibrary;
import com.dwinovo.numen.api.agent.provider.ThinkingPlan;
import com.dwinovo.numen.api.client.agent.ClientCompanions;
import com.dwinovo.numen.api.client.agent.ClientLibraries;
import com.dwinovo.numen.api.client.agent.CompanionView;
import com.dwinovo.numen.api.client.agent.ConversationStatus;
import com.dwinovo.numen.api.client.agent.ConversationStatuses;
import com.dwinovo.numen.api.client.agent.Conversations;
import com.dwinovo.numen.api.client.agent.KnownSkins;
import com.dwinovo.numen.api.client.agent.NumenRoster;
import com.dwinovo.numen.api.client.data.ClientPrefs;
import com.dwinovo.numen.api.client.screen.Nb;
import com.dwinovo.numen.api.client.screen.UiTheme;
import com.dwinovo.numen.api.client.skin.CompanionFace;
import com.dwinovo.numen.api.client.ui.Ease;
import com.dwinovo.numen.api.client.ui.HeadMotion;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.TextSwap;
import com.dwinovo.numen.api.client.ui.NumenStyle;
import com.dwinovo.numen.api.client.ui.TextWrap;
import com.dwinovo.numen.api.client.ui.Tween;
import com.dwinovo.numen.api.client.ui.mc.McDrawSurface;
import com.dwinovo.numen.api.client.ui.mc.VectorTextures;
import com.dwinovo.numen.api.data.ModLanguageData;
import com.dwinovo.numen.api.mind.LibraryDesk;
import com.dwinovo.numen.api.owner.Libraries;
import com.dwinovo.numen.api.mind.Slot;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.language.I18n;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 聊天页的外壳,照原型:左边一条可以收起的会话列,中间是对话(名字胶囊浮在它上面),右边点胶囊滑出她的资料面板。
 * 本类管这三块的画法、动画与点击;对话与输入行(中间那块里的东西)仍归屏幕摆,它只告诉屏幕中间留给它的矩形。
 *
 * <p>所有尺寸是 Numen 虚拟单位(见 {@code UiScale}),照原型里的 px。面板左缘到右缘依次是 侧栏、对话、资料面板;
 * 侧栏收起时只剩一条 {@link #SIDE_MINI} 宽的头像道,头像、开关与底部图标留在同一个横坐标上,宽度动画里它们不动。
 */
public final class ChatPage {

    /** 屏幕要告诉本页的事,与它此刻能做的事。 */
    public interface Host {
        /** 左栏列出的会话(已按搜索词筛过)。 */
        List<Conversation> rows();

        /** 面板对着的会话;没有 = null。 */
        Conversation current();

        void open(Conversation c);

        /** 底部"新同伴"。 */
        void summon();

        /** 底部"设置":设置的首页。 */
        void openSettings();

        /** 资料面板的"声线"一行:设置里的声线一节。 */
        void openVoiceSettings();

        /** 资料面板的"权限"一行:设置里的权限一节。 */
        void openPermissionSettings();

        /** 她此刻的一行状态("在线"、"正在输入…"),群是成员数;和左栏第二行的"在干什么"同一个出处。 */
        String statusLine(Conversation c, long nowMs);

        /** 她此刻在干什么(第二行),没有 = null。 */
        String activity(Conversation c, long nowMs);

        void tip(String text, int x, int y);

        /** 有模态卡或浮层在场:本页不接指针。 */
        boolean covered();

        /** 搜索框:左栏顶上的输入框住在这个矩形里,由屏幕摆它的真控件。 */
        void placeSearch(int x, int y, int w, int h, boolean visible);
    }

    // ---- 尺寸,照原型 ----
    public static final int SIDE_FULL = 120;
    public static final int SIDE_MINI = 36;
    public static final int PANE_W = 118;
    private static final int SHEAD_H = 30;
    private static final int ROW_H = 28;
    private static final int FOOT_ROW_H = 22;
    private static final int FOOT_H = 4 + FOOT_ROW_H + 2 + FOOT_ROW_H + 4;
    private static final int ICON = 10;
    private static final int PILL_H = 20;
    private static final int PILL_TOP = 6;
    private static final int PILL_NAME_MAX = 90;
    private static final float PANEL_R = com.dwinovo.numen.api.client.screen.PageKit.PANEL_R;

    private final Host host;
    private final Font font;
    private final Map<String, Tween> hovers = new HashMap<>();
    /** 她的资料面板里"模型"那行的值换了:换字过渡(原型的 swapText)。 */
    private final Map<UUID, TextSwap> modelLineSwap = new HashMap<>();

    /** 侧栏收没收、资料面板开没开:记在这台电脑的界面偏好里,面板关了再开还是原样(一打开就在位,不重放过渡)。 */
    private boolean mini = ClientPrefs.railCollapsed();
    private boolean paneOpen = ClientPrefs.paneOpen();
    private boolean modelsOpen;
    private final Tween miniT = new Tween(mini ? 1f : 0f);
    /** 侧栏里的字、搜索框淡出淡入:原型里它们的不透明度走 320 毫秒,宽度与箭头翻面走 480。 */
    private final Tween labelT = new Tween(mini ? 0f : 1f);
    private final Tween paneT = new Tween(paneOpen ? 1f : 0f);
    private final Tween modelsT = new Tween(0f);
    private final Tween thinkT = new Tween(0f);
    private PanelPalette pal = PanelPalette.of(true, PanelPalette.DEFAULT_ACCENT);

    // 这一帧的几何
    private int px, py, pw, ph;
    private float sideW;
    private float paneW;
    private int rosterTop, rosterBottom;
    private float rosterScroll;
    private float paneScroll;
    private boolean modelsDrawn;

    /** 这一帧画出来的可点的东西。 */
    private record Hit(int x, int y, int w, int h, Runnable run, String tip) {

        boolean has(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    private final java.util.ArrayList<Hit> hits = new java.util.ArrayList<>();

    public ChatPage(Host host, Font font) {
        this.host = host;
        this.font = font;
        if (paneOpen) askPaneData();
    }

    // ---- 几何,屏幕摆中间那块要用 ----

    /** 对话那块的左缘、宽(侧栏与资料面板让出来之后)。 */
    public int mainX() {
        return px + Math.round(sideW);
    }

    public int mainW() {
        return pw - Math.round(sideW) - Math.round(paneW);
    }

    public boolean paneOpen() {
        return paneOpen;
    }

    public void togglePane() {
        setPane(!paneOpen);
    }

    private void setPane(boolean open) {
        paneOpen = open;
        ClientPrefs.setPaneOpen(open);
        if (open) askPaneData();
    }

    /** 资料面板要读她的模型档案与权限档位:开的时候要一次最新的。 */
    private void askPaneData() {
        ClientCompanions.library().ask(LibraryDesk.PROVIDER);
        ClientCompanions.library().ask(Libraries.PERMISSION);
    }

    private void setMini(boolean collapsed) {
        mini = collapsed;
        ClientPrefs.setRailCollapsed(collapsed);
    }

    // ---- 画 ----

    /**
     * 画面板底、侧栏、资料面板({@code away}:被别的页推走了多少 0..1,满了什么也不画)。对话与输入行在这之后由屏幕画在 {@link #mainX} 起的矩形里,名字胶囊再用 {@link #renderPill} 压在它们上面。
     */
    public void renderBase(GuiGraphics g, int px, int py, int pw, int ph, int mouseX, int mouseY, long now, float away) {
        this.px = px;
        this.py = py;
        this.pw = pw;
        this.ph = ph;
        pal = PanelPalette.of(UiTheme.current().isDark(), PanelPalette.DEFAULT_ACCENT);
        int dur = ClientPrefs.motion(Ease.T3);
        miniT.to(mini ? 1f : 0f, dur, now);
        labelT.to(mini ? 0f : 1f, ClientPrefs.motion(Ease.T2), now);
        paneT.to(paneOpen ? 1f : 0f, dur, now);
        modelsT.to(modelsOpen ? 1f : 0f, dur, now);
        sideW = SIDE_FULL + (SIDE_MINI - SIDE_FULL) * miniT.at(now);
        paneW = PANE_W * paneT.at(now);
        hits.clear();
        boolean live = !host.covered();
        IDrawSurface s = new McDrawSurface(g, font);

        if (away >= 0.99f) return;   // 整页盖着(设置、召唤):面板底由那一页自己铺
        com.dwinovo.numen.api.client.screen.PageKit.panelBody(s, pal, px, py, pw, ph);
        // 别的页推进来时,这一页往左退 30% 并淡出(原型的 .page.out-l);面板底不动
        g.pose().pushPose();
        g.pose().translate(-0.3f * pw * away, 0, 0);
        float before = com.dwinovo.numen.api.client.ui.mc.UiAlpha.push(1f - away);
        renderSide(g, s, live ? mouseX : -1, live ? mouseY : -1, now);
        if (paneW > 0.5f) renderPane(g, s, live ? mouseX : -1, live ? mouseY : -1, now);
        com.dwinovo.numen.api.client.ui.mc.UiAlpha.pop(before);
        g.pose().popPose();
    }

    private float hairline() {
        return 1f / VectorTextures.unit();
    }

    // ---- 侧栏 ----

    private void renderSide(GuiGraphics g, IDrawSurface s, int mx, int my, long now) {
        float hp = hairline();
        int w = Math.round(sideW);
        float labelA = labelT.at(now);
        // 底色:整块面板的圆角形状裁到侧栏的宽,左边两角跟着面板
        s.pushScissor(px, py, w, ph);
        s.roundRect(px, py, pw, ph, PANEL_R, pal.s1(), 0, 0f);
        s.popScissor();
        s.roundRect(px + w - hp, py, hp, ph, 0f, pal.hair(), 0, 0f);

        // 抬头:收起的开关、搜索框
        int tx = px + 9, ty = py + (SHEAD_H - 18) / 2;
        boolean tHot = inside(mx, my, tx, ty, 18, 18);
        float tH = hover("tog", tHot, now);
        s.roundRect(tx, ty, 18, 18, 3f, PanelPalette.fade(pal.s2(), tH), 0, 0f);
        icon(g, s, "left", tx + 4, ty + 4, ICON, mix(pal.text2(), pal.text(), tH), 180f * miniT.at(now));
        hits.add(new Hit(tx, ty, 18, 18, () -> setMini(!mini),
                I18n.get(mini ? ModLanguageData.Keys.SIDE_EXPAND : ModLanguageData.Keys.SIDE_COLLAPSE)));
        int sx = tx + 18 + 5, sw = px + w - 5 - sx, sh = 17, sy = py + (SHEAD_H - sh) / 2;
        boolean searching = sw > 24 && labelA > 0.5f;
        if (sw > 12 && labelA > 0.02f) {
            s.roundRect(sx, sy, sw, sh, 4f, 0, PanelPalette.fade(pal.s3(), labelA), hp);
            icon(g, s, "search", sx + 5, sy + (sh - 8) / 2, 8, PanelPalette.fade(pal.text3(), labelA), 0f);
        }
        host.placeSearch(sx + 5 + 8 + 4, sy, Math.max(0, sw - 5 - 8 - 4 - 4), sh, searching);
        s.roundRect(px, py + SHEAD_H - hp, w, hp, 0f, pal.hair(), 0, 0f);

        // 会话行
        rosterTop = py + SHEAD_H;
        int footTop = py + ph - FOOT_H;
        rosterBottom = footTop;
        List<Conversation> rows = host.rows();
        int content = rows.size() * ROW_H + 8;
        rosterScroll = Math.max(0f, Math.min(rosterScroll, Math.max(0, content - (rosterBottom - rosterTop))));
        s.pushScissor(px, rosterTop, w, rosterBottom - rosterTop);
        int y = rosterTop + 4 - Math.round(rosterScroll);
        for (Conversation c : rows) {
            if (y + ROW_H > rosterTop && y < rosterBottom) row(g, s, c, px + 4, y, w - 8, mx, my, now, labelA);
            y += ROW_H;
        }
        s.popScissor();

        // 底部:新同伴、设置
        s.roundRect(px, footTop, w, hp, 0f, pal.hair(), 0, 0f);
        footRow(g, s, "new", "plus", I18n.get(ModLanguageData.Keys.SIDE_NEW_COMPANION), px + 4, footTop + 4, w - 8, mx, my, now,
                labelA, host::summon);
        footRow(g, s, "set", "gear", I18n.get(ModLanguageData.Keys.SIDE_SETTINGS), px + 4, footTop + 4 + FOOT_ROW_H + 2, w - 8,
                mx, my, now, labelA, host::openSettings);
    }

    private void footRow(GuiGraphics g, IDrawSurface s, String key, String icon, String label, int x, int y, int w, int mx,
                         int my, long now, float labelA, Runnable run) {
        boolean hot = inside(mx, my, x, y, w, FOOT_ROW_H);
        float h = hover("foot:" + key, hot, now);
        float expanded = labelA;
        int ix = x + 5, iy = y + (FOOT_ROW_H - 18) / 2;
        // 展开时整行亮;收起时只亮那个 18 的图标格
        s.roundRect(x, y, w, FOOT_ROW_H, 3f, PanelPalette.fade(pal.s2(), h * expanded), 0, 0f);
        s.roundRect(ix, iy, 18, 18, 3f, PanelPalette.fade(pal.s2(), h * (1f - expanded)), 0, 0f);
        icon(g, s, icon, ix + 4, iy + 4, ICON, mix(pal.text2(), pal.text(), h), 0f);
        if (labelA > 0.02f) {
            text(s, Nb.clip(font, label, x + w - 5 - (ix + 18 + 6)), ix + 18 + 6, y + (FOOT_ROW_H - 8) / 2 + 1,
                    PanelPalette.fade(mix(pal.text2(), pal.text(), h), labelA));
        }
        hits.add(new Hit(x, y, w, FOOT_ROW_H, run, mini ? label : null));
    }

    private void row(GuiGraphics g, IDrawSurface s, Conversation c, int x, int y, int w, int mx, int my, long now,
                     float labelA) {
        boolean sel = host.current() != null && host.current().id().equals(c.id());
        boolean hot = inside(mx, my, x, y, w, ROW_H) && my >= rosterTop && my < rosterBottom;
        float h = hover("row:" + c.id(), hot, now);
        float selT = anim("rowsel:" + c.id(), sel ? 1f : 0f, Ease.T1, Tween.Curve.SHEET, now);
        int bg = NumenStyle.mixColor(PanelPalette.fade(pal.s1(), h), pal.s2(), selT);
        s.roundRect(x, y, w, ROW_H, 3f, bg, 0, 0f);
        int ax = x + 5, ay = y + (ROW_H - 18) / 2;
        avatar(g, s, c, "row:" + c.id(), ax, ay, 18, hot ? lookAt(mx, my, ax, ay, 18) : null, now);
        if (labelA > 0.02f) {
            ConversationStatus st = ConversationStatuses.of(c, sel);
            Meta meta = metaOf(c, st, now);
            int metaW = meta.width(font);
            int tx = ax + 18 + 6, room = x + w - 5 - tx - (metaW > 0 ? metaW + 6 : 0);
            String act = host.activity(c, now);
            String line = act != null ? act : previewLine(c);
            int sub = st == ConversationStatus.WAITING ? pal.waiting() : st == ConversationStatus.ERROR ? pal.err() : pal.text2();
            text(s, "§l" + Nb.clip(font, name(c), room), tx, y + 4, PanelPalette.fade(pal.text(), labelA));
            text(s, Nb.clip(font, line, room), tx, y + 15, PanelPalette.fade(sub, labelA));
            meta.draw(s, font, x + w - 5 - metaW, y + 5, labelA, pal);
        }
        final Conversation conv = c;
        hits.add(new Hit(x, Math.max(y, rosterTop), w, Math.min(ROW_H, rosterBottom - Math.max(y, rosterTop)),
                () -> host.open(conv), mini ? name(c) : null));
    }

    /**
     * 行右端那一小块(原型的 metaHTML):有新话是未读数的徽标、等你是"?"、出错是"!"、在干活是干了多久、群与闲着的是离最后一句话多久。
     * 都从已有的数据来:会话记录的时间戳、她的状态。不在线的"离开多久"没有来源,留空。
     */
    private record Meta(String text, int badge) {

        static final Meta NONE = new Meta("", 0);

        int width(Font font) {
            if (text.isEmpty()) return 0;
            return badge != 0 ? Math.max(12, font.width(text) + 6) : font.width(text);
        }

        void draw(IDrawSurface s, Font font, int x, int y, float alpha, PanelPalette pal) {
            if (text.isEmpty() || alpha <= 0.02f) return;
            if (badge != 0) {
                int w = width(font);
                s.roundRect(x, y, w, 12, 6f, PanelPalette.fade(badge, alpha), 0, 0f);
                s.drawText(text, x + (w - font.width(text)) / 2, y + 2, PanelPalette.fade(PanelPalette.ON_ACCENT, alpha), false);
            } else {
                s.drawText(text, x, y, PanelPalette.fade(pal.text3(), alpha), false);
            }
        }
    }

    private Meta metaOf(Conversation c, ConversationStatus st, long now) {
        Conversations convos = Conversations.instance();
        UUID her = convos.soloOf(c);
        var last = ConversationPreview.last(c);
        Meta ago = last == null ? Meta.NONE : new Meta(ago(now - last.ts()), 0);
        if (her == null) return ago;
        return switch (st) {
            case NEW -> new Meta(String.valueOf(Math.max(1, ConversationPreview.unseenCount(c, convos.lastSeen(c)))), pal.accent());
            case WAITING -> new Meta("?", pal.waiting());
            case ERROR -> new Meta("!", pal.err());
            case WORKING -> {
                long woke = ConversationPreview.wokeAt(c);
                yield woke <= 0 ? Meta.NONE : new Meta(clock(now - woke), 0);
            }
            case NONE -> ConversationStatuses.online(her) ? ago : Meta.NONE;
        };
    }

    /** 离现在多久:一分钟内"现在",再按分、时、天。 */
    private static String ago(long ms) {
        if (ms < 60_000L) return I18n.get(ModLanguageData.Keys.RAIL_WHEN_NOW);
        if (ms < 3_600_000L) return I18n.get(ModLanguageData.Keys.RAIL_WHEN_MIN, ms / 60_000L);
        if (ms < 86_400_000L) return I18n.get(ModLanguageData.Keys.RAIL_WHEN_HOUR, ms / 3_600_000L);
        return I18n.get(ModLanguageData.Keys.RAIL_WHEN_DAY, ms / 86_400_000L);
    }

    /** 干活干了多久:分:秒。 */
    private static String clock(long ms) {
        long secs = Math.max(0L, ms / 1000L);
        return secs / 60 + ":" + (secs % 60 < 10 ? "0" : "") + secs % 60;
    }

    private String previewLine(Conversation c) {
        String draft = Conversations.instance().draft(c);
        if (!draft.isEmpty() && !(host.current() != null && host.current().id().equals(c.id()))) {
            return I18n.get(ModLanguageData.Keys.RAIL_DRAFT) + ": " + draft;
        }
        var last = ConversationPreview.last(c);
        return last == null ? I18n.get(ModLanguageData.Keys.RAIL_EMPTY) : last.text().replace('\n', ' ');
    }

    private String name(Conversation c) {
        return c.displayName(NumenRoster.instance()::name);
    }

    // ---- 头像 ----

    private HeadMotion.Look lookAt(int mx, int my, int ax, int ay, int size) {
        return HeadMotion.lookAt(mx - (ax + size / 2f), my - (ay + size / 2f), size);
    }

    /** 画一个会话的头像:她是立方体头(按状态转、缩、浮),群是两张叠着的脸;带状态的圈与点。 */
    private void avatar(GuiGraphics g, IDrawSurface s, Conversation c, String key, int x, int y, int size,
                        HeadMotion.Look look, long now) {
        UUID her = Conversations.instance().soloOf(c);
        if (her == null) {
            group(g, s, c, x, y, size);
            return;
        }
        ConversationStatus st = ConversationStatuses.of(c, host.current() != null && host.current().id().equals(c.id()));
        boolean online = ConversationStatuses.online(her);
        boolean busy = st == ConversationStatus.WORKING;
        HeadMotion m = CompanionFace.motion(key, busy, online ? look : null, now);
        // 离线的头发灰变淡走 480(.av>img 的 filter 与 opacity),等你的圈走 320,小点弹簧放大走 480
        float off = anim(key + ":off", online ? 0f : 1f, Ease.T3, Tween.Curve.SHEET, now);
        int tint = NumenStyle.mixColor(0xFFFFFFFF, 0x6BC0C0C0, off);
        float ringA = anim(key + ":ring", st == ConversationStatus.WAITING ? 1f : 0f, Ease.T2, Tween.Curve.SHEET, now);
        if (ringA > 0.01f) {
            float ring = size * 1.4f;
            s.roundRect(x + size / 2f - ring / 2f, y + size / 2f - ring / 2f, ring, ring, ring * 0.2f, 0,
                    PanelPalette.fade(pal.waiting(), breathe(now) * ringA), Math.max(1f, ring * 0.06f));
        }
        CompanionFace.drawHead(g, s, her, KnownSkins.of(her), m, x, y, size, tint);
        boolean dotOn = st == ConversationStatus.NEW || st == ConversationStatus.ERROR;
        float dotS = anim(key + ":dot", dotOn ? 1f : 0f, Ease.T3, Tween.Curve.SPRING, now);
        if (dotS > 0.01f) {
            float d = 6f * dotS;
            float cx = x + size - size * 0.14f - 3f - 2 + 3f, cy = y - size * 0.14f + 1 + 3f;
            int dotColor = st == ConversationStatus.ERROR ? pal.err() : pal.accent();
            s.roundRect(cx - d / 2f - 1.3f * dotS, cy - d / 2f - 1.3f * dotS, d + 2.6f * dotS, d + 2.6f * dotS, (d + 2.6f * dotS) / 2f, pal.solid(), 0, 0f);
            s.roundRect(cx - d / 2f, cy - d / 2f, d, d, d / 2f, dotColor, 0, 0f);
        }
    }

    private void group(GuiGraphics g, IDrawSurface s, Conversation c, int x, int y, int size) {
        List<UUID> members = Conversations.instance().membersAlive(c);
        int small = Math.round(size * 0.72f);
        if (members.isEmpty()) return;
        com.dwinovo.numen.api.client.skin.CompanionFace.draw(g, members.get(0), KnownSkins.of(members.get(0)), x, y, small);
        if (members.size() > 1) {
            int bx = x + size - small, by = y + size - small;
            s.roundRect(bx - 1.2f, by - 1.2f, small + 2.4f, small + 2.4f, 2f, pal.solid(), 0, 0f);
            com.dwinovo.numen.api.client.skin.CompanionFace.draw(g, members.get(1), KnownSkins.of(members.get(1)), bx, by, small);
        }
    }

    /**
     * 原型的 {@code @keyframes breathe}:一圈 1.8 秒,前半程从 1 缓入缓出到 0.35,后半程回到 1(每一半是 ease-in-out)。
     */
    private static float breathe(long now) {
        float p = (now % 1800L) / 1800f;
        float seg = Ease.inOut(p < 0.5f ? p * 2f : (p - 0.5f) * 2f);
        return p < 0.5f ? 1f - 0.65f * seg : 0.35f + 0.65f * seg;
    }

    // ---- 名字胶囊 ----

    /** 浮在对话上面的名字胶囊:悬停时露出箭头(资料面板已开时只加深),点它开关资料面板,右键弹菜单。 */
    public void renderPill(GuiGraphics g, int mouseX, int mouseY, long now) {
        Conversation c = host.current();
        if (c == null) return;
        IDrawSurface s = new McDrawSurface(g, font);
        boolean live = !host.covered();
        String name = Nb.clip(font, name(c), PILL_NAME_MAX);
        int nameW = font.width("§l" + name);
        float cx = mainX() + mainW() / 2f;
        // 对话顶上一道渐隐,字不会在胶囊后面硬切
        fadeTop(s);
        int baseW = 3 + 14 + 5 + nameW + 5 - 5 + 8;
        // 胶囊的箭头:悬停且资料面板没开才长出来
        boolean over = live && mouseX >= cx - baseW / 2f - 8 && mouseX < cx + baseW / 2f + 8
                && mouseY >= py + PILL_TOP && mouseY < py + PILL_TOP + PILL_H;
        // 原型的 .chev:宽度与外距走 320 毫秒(一共撑开 11),它自己的不透明度走 160
        float chevW = anim("chev:w", over && !paneOpen ? 1f : 0f, Ease.T2, Tween.Curve.SHEET, now);
        float chev = anim("chev:a", over && !paneOpen ? 1f : 0f, Ease.T1, Tween.Curve.SHEET, now);
        float w = baseW + 11 * chevW;
        float x = cx - w / 2f, y = py + PILL_TOP;
        boolean hot = live && mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + PILL_H;
        float h = hover("pill", hot, now);
        // 实色的面、一圈发丝线,不带阴影
        s.roundRect(x, y, w, PILL_H, 5f, pal.solid(), pal.s2(), hairline());
        s.roundRect(x, y, w, PILL_H, 5f, PanelPalette.fade(pal.s1(), h), 0, 0f);
        UUID her = Conversations.instance().soloOf(c);
        if (her != null) {
            ConversationStatus st = ConversationStatuses.of(c, true);
            HeadMotion m = CompanionFace.motion("pill:" + c.id(), st == ConversationStatus.WORKING, null, now);
            CompanionFace.drawHead(g, s, her, KnownSkins.of(her), m, Math.round(x + 3), Math.round(y + 3), 14,
                    ConversationStatuses.online(her) ? 0xFFFFFFFF : 0x6BC0C0C0);
        } else {
            group(g, s, c, Math.round(x + 3), Math.round(y + 3), 14);
        }
        text(s, "§l" + name, Math.round(x + 3 + 14 + 5), Math.round(y + (PILL_H - 8) / 2f) + 1, pal.text());
        if (chev > 0.02f) {
            icon(g, s, "right", Math.round(x + w - 8 - 7 - 1), Math.round(y + (PILL_H - 8) / 2f), 8,
                    PanelPalette.fade(pal.text3(), chev), 0f);
        }
        hits.add(new Hit(Math.round(x), Math.round(y), Math.round(w), PILL_H, this::togglePane, null));
    }

    private void fadeTop(IDrawSurface s) {
        int x = mainX(), w = mainW();
        for (int i = 0; i < 8; i++) {
            float a = 1f - (i + 0.5f) / 8f;
            s.roundRect(x, py + 2 * i + (i == 0 ? 0 : 0), w, 2, 0f, PanelPalette.fade(pal.solid(), a * 0.94f), 0, 0f);
        }
    }

    // ---- 她的资料面板 ----

    private void renderPane(GuiGraphics g, IDrawSurface s, int mx, int my, long now) {
        Conversation c = host.current();
        if (c == null) return;
        float hp = hairline();
        int left = px + pw - Math.round(paneW);
        s.roundRect(left, py, hp, ph, 0f, pal.hair(), 0, 0f);
        s.pushScissor(left, py, Math.round(paneW), ph);
        int x = left + 7, w = PANE_W - 14;
        int y = py + 6 - Math.round(paneScroll);
        UUID her = Conversations.instance().soloOf(c);

        // 头像、名字、状态
        int headTop = y + 14;
        boolean overHead = inside(mx, my, left, headTop - 6, PANE_W, 40 + 6 + 3 + 22 + 8);
        avatar(g, s, c, "pane:" + c.id(), left + PANE_W / 2 - 20, headTop, 40,
                overHead ? lookAt(mx, my, left + PANE_W / 2 - 20, headTop, 40) : null, now);
        String nm = "§l" + Nb.clip(font, name(c), w);
        text(s, nm, left + (PANE_W - font.width(nm)) / 2, headTop + 40 + 3 + 1, pal.text());
        String status = Nb.clip(font, host.statusLine(c, now), w);
        text(s, status, left + (PANE_W - font.width(status)) / 2, headTop + 40 + 3 + 11 + 3 + 1, pal.text2());
        y = headTop + 40 + 3 + 11 + 3 + 11 + 8 + 6;
        // 关闭
        int cx = left + PANE_W - 5 - 18, cy = py + 5;
        boolean cHot = inside(mx, my, cx, cy, 18, 18);
        float cH = hover("close", cHot, now);
        s.roundRect(cx, cy, 18, 18, 3f, PanelPalette.fade(pal.s1(), cH), 0, 0f);
        icon(g, s, "x", cx + 4, cy + 4, ICON, mix(pal.text2(), pal.text(), cH), 0f);
        hits.add(new Hit(cx, cy, 18, 18, () -> setPane(false), I18n.get(ModLanguageData.Keys.PANE_CLOSE)));

        if (her != null) {
            y = paneRows(g, s, her, x, y, w, mx, my, now);
        }
        paneContent = (y + Math.round(paneScroll)) - py;
        s.popScissor();
    }

    private int paneContent;

    /** 资料面板里的一组行:人设、模型(点开是模型列表与思考档位)、声线、权限。 */
    private int paneRows(GuiGraphics g, IDrawSurface s, UUID her, int x, int y, int w, int mx, int my, long now) {
        CompanionView view = ClientCompanions.getOrCreate(her);
        float hp = hairline();
        int top = y;
        int rowsTop = y;
        // 先算高度:组的底色要先画
        float models = modelsT.at(now);
        // 展开的那一截里面的东西:不透明度走 320,高度走 480(原型的 .coll)
        float modelsFade = anim("models:fade", modelsOpen ? 1f : 0f, Ease.T2, Tween.Curve.SHEET, now);
        List<ClientLibraries.Provider> providers = providers();
        var bound = view.binding(Slot.PROVIDER);
        ClientLibraries.Provider cur = bound == null ? null
                : ClientLibraries.provider(bound.bound(), ClientCompanions.viewer());
        // 她的档位按她绑的这个型号的思考计划解析:型号不提供的档位照 ThinkingPlan 的规矩落回自动
        ThinkingPlan plan = planOf(cur);
        ThinkingLevel level = plan.effective(view.thinking());
        boolean thinks = plan.steps().size() > 1;
        // 模型名在放得下的宽度里折行(原型的 .pmi .nm),行高跟着字走;思考行的标签放不下也折
        int itemW = w - 6;
        int listH = 5 + (thinks ? thinkHeight(plan, level, w) : 0);
        for (ClientLibraries.Provider p : providers) listH += modelRowHeight(modelLines(p, itemW));
        int unfolded = Math.round(listH * Ease.sheet(1f) * models);
        int rowH = 26;
        int total = rowH * 4 + unfolded;
        s.roundRect(x, y, w, total, 4f, pal.s1(), 0, 0f);
        s.pushScissor(x, y, w, total);

        // 人设
        String persona = view.personaName();
        paneRow(g, s, "set", "person", I18n.get(ModLanguageData.Keys.PANE_PERSONA),
                persona == null ? I18n.get(ModLanguageData.Keys.PANE_NONE) : persona, 1f, x, y, w, rowH, mx, my, now, false, 0f, null);
        y += rowH;
        // 模型
        String modelNow = cur == null ? I18n.get(ModLanguageData.Keys.PANE_NONE) : cur.name() + " · " + levelLabel(plan, level);
        TextSwap swap = modelLineSwap.computeIfAbsent(her, k -> new TextSwap(modelNow));
        String modelLine = swap.text(modelNow, now, ClientPrefs.reducedMotion());
        float modelLineA = swap.alpha(now);
        s.roundRect(x + 26, y, w - 26, hp, 0f, pal.hair(), 0, 0f);
        paneRow(g, s, "model", "spark", I18n.get(ModLanguageData.Keys.PANE_MODEL), modelLine, modelLineA, x, y, w, rowH, mx, my, now,
                true, models, () -> modelsOpen = !modelsOpen);
        y += rowH;
        if (unfolded > 0) {
            s.pushScissor(x, y, w, unfolded);
            int ly = y + 2;
            for (ClientLibraries.Provider p : providers) {
                List<String> lines = modelLines(p, itemW);
                int rh = modelRowHeight(lines);
                modelItem(g, s, view, p, cur, lines, x + 3, ly, itemW, rh, mx, my, now, modelsFade);
                ly += rh;
            }
            if (thinks) thinking(g, s, view, plan, level, x, ly + 3, w, mx, my, now, modelsFade);
            s.popScissor();
            y += unfolded;
        }
        // 声线
        var voice = view.binding(Slot.VOICE);
        s.roundRect(x + 26, y, w - 26, hp, 0f, pal.hair(), 0, 0f);
        paneRow(g, s, "voice", "wave", I18n.get(ModLanguageData.Keys.PANE_VOICE),
                voice == null ? I18n.get(ModLanguageData.Keys.PANE_NONE) : voice.id(), 1f, x, y, w, rowH, mx, my, now, false, 0f,
                host::openVoiceSettings);
        y += rowH;
        // 权限
        s.roundRect(x + 26, y, w - 26, hp, 0f, pal.hair(), 0, 0f);
        paneRow(g, s, "perm", "shield", I18n.get(ModLanguageData.Keys.PANE_PERMISSIONS), permissionCounts(her), 1f, x, y, w, rowH,
                mx, my, now, false, 0f, host::openPermissionSettings);
        y += rowH;
        s.popScissor();
        return y + 8;
    }

    /** 库里的表按版本缓存:表没变就不重新解析(面板开着时每帧都要用)。 */
    private List<ClientLibraries.Provider> providers = List.of();
    private long providersVersion = -1;
    private ClientLibraries.Permission permission = ClientLibraries.Permission.EMPTY;
    private long permissionVersion = -1;

    private List<ClientLibraries.Provider> providers() {
        long version = ClientCompanions.library().version(LibraryDesk.PROVIDER);
        if (version != providersVersion) {
            providersVersion = version;
            providers = ClientLibraries.providersInUse();
        }
        return providers;
    }

    private ClientLibraries.Permission permission() {
        long version = ClientCompanions.library().version(Libraries.PERMISSION);
        if (version != permissionVersion) {
            permissionVersion = version;
            permission = ClientLibraries.permission();
        }
        return permission;
    }

    private String permissionCounts(UUID her) {
        int allow = 0, ask = 0, deny = 0;
        for (ClientLibraries.PermissionTier t : permission().tiers()) {
            if (!her.equals(t.companion())) continue;
            switch (t.tier()) {
                case "allow" -> allow++;
                case "ask" -> ask++;
                case "deny" -> deny++;
                default -> { }
            }
        }
        return I18n.get(ModLanguageData.Keys.PANE_PERMISSION_COUNTS, allow, ask, deny);
    }

    /** 一行:左边 13 的小图标格、两行字(标题、单行省略的值)、右边的箭头(模型行点开时转 90°)。 */
    private void paneRow(GuiGraphics g, IDrawSurface s, String key, String icon, String title, String value, float valueA, int x,
                         int y, int w, int h, int mx, int my, long now, boolean expandable, float openT, Runnable run) {
        boolean hot = run != null && inside(mx, my, x, y, w, h) && my >= py && my < py + ph;
        float hv = hover("li:" + key, hot, now);
        if (run != null) s.roundRect(x, y, w, h, 0f, PanelPalette.fade(pal.s1(), hv), 0, 0f);
        int sq = 13, sx = x + 7, sy = y + (h - sq) / 2;
        icon(g, s, icon, sx + 2, sy + 2, 9, pal.text(), 0f);
        int tx = x + 7 + sq + 6, right = x + w - 7 - (run != null ? 10 + 6 : 0);
        text(s, Nb.clip(font, title, right - tx), tx, y + 2 + 1, pal.text());
        text(s, Nb.clip(font, value, right - tx), tx, y + 2 + 11 + 1, PanelPalette.fade(pal.text3(), valueA));
        if (run != null) {
            icon(g, s, "right", x + w - 7 - 10, y + (h - 10) / 2, 10, pal.text3(), 90f * openT);
            hits.add(new Hit(x, Math.max(y, py), w, h, run, null));
        }
    }

    /** 模型名折成几行:图标、勾和内边距之外的宽度。 */
    private List<String> modelLines(ClientLibraries.Provider p, int rowW) {
        List<String> lines = TextWrap.wrap(p.name(), Math.max(8, rowW - 4 - 8 - 4 - 4 - 8 - 4), font::width, 0);
        return lines.isEmpty() ? List.of("") : lines;
    }

    /** 原型的 .pmi:最矮 18;折行时是上下内边距 2、字的上下内边距 1、每行 10。 */
    private static int modelRowHeight(List<String> lines) {
        return Math.max(18, 6 + lines.size() * 10);
    }

    private void modelItem(GuiGraphics g, IDrawSurface s, CompanionView view, ClientLibraries.Provider p,
                           ClientLibraries.Provider cur, List<String> lines, int x, int y, int w, int h, int mx, int my, long now,
                           float fa) {
        boolean on = cur != null && cur.id().equals(p.id());
        boolean hot = inside(mx, my, x, y, w, h);
        float hv = hover("pmi:" + p.id(), hot, now);
        s.roundRect(x, y, w, h, 3f, PanelPalette.fade(pal.s1(), hv * fa), 0, 0f);
        String logo = "provider/" + p.provider();
        int tx = x + 4;
        if (p.provider() != null && VectorTextures.has(logo)) {
            icon(g, s, logo, tx, y + 5, 8, PanelPalette.fade(on ? pal.text() : pal.text2(), fa), 0f);
        }
        tx += 8 + 4;
        float onT = anim("pmi:on:" + p.id(), on ? 1f : 0f, Ease.T1, Tween.Curve.SHEET, now);
        int nameColor = PanelPalette.fade(mix(mix(pal.text2(), pal.text(), hv), pal.text(), onT), fa);
        for (int i = 0; i < lines.size(); i++) text(s, lines.get(i), tx, y + 5 + i * 10, nameColor);
        if (onT > 0.02f) icon(g, s, "check", x + w - 4 - 8, y + 5, 8, PanelPalette.fade(pal.accent(), onT * fa), 0f);
        hits.add(new Hit(x, y, w, h, () -> view.bind(Slot.PROVIDER, p.id()), p.name()));
    }

    /**
     * 思考档位:"思考"与一排点,只有她绑的这个型号提供的那几档;当前档是一颗放大的实心点,"自动"是一颗空心的圈
     * (不发任何思考参数,所以不是实心)。档位是她自己的,换它不动档案。
     */
    private void thinking(GuiGraphics g, IDrawSurface s, CompanionView view, ThinkingPlan plan, ThinkingLevel level, int x,
                          int y, int w, int mx, int my, long now, float fa) {
        float hp = hairline();
        s.roundRect(x, y - 3, w, hp, 0f, PanelPalette.fade(pal.hair(), fa), 0, 0f);
        List<ThinkingPlan.Step> all = plan.steps();
        int dot = 7, gap = 2, padX = 3;
        int boxW = all.size() * dot + (all.size() - 1) * gap + 2 * padX, boxH = 11;
        // 原型的 .pthink:左边"思考 + 档名"、右边点,中间至少 4;放不下档名就折到第二行,两边竖向居中
        String word = I18n.get(ModLanguageData.Keys.GUI_PROVIDERS_THINKING), cur = levelLabel(plan, level);
        ThinkLayout mode = thinkLayout(word, cur, w, boxW);
        int labelH = mode == ThinkLayout.WRAPPED ? 22 : 11, contentH = thinkContentH(mode);
        int ly = y + 4 + (mode == ThinkLayout.STACKED ? 0 : (contentH - labelH) / 2);
        text(s, word, x + 7, ly + 1, PanelPalette.fade(pal.text(), fa));
        int curColor = PanelPalette.fade(pal.text3(), fa);
        switch (mode) {
            case BESIDE -> text(s, cur, x + 7 + font.width(word + " "), ly + 1, curColor);
            case WRAPPED -> text(s, Nb.clip(font, cur, w - 14 - boxW - 4), x + 7, ly + 1 + 11, curColor);
            case STACKED -> text(s, Nb.clip(font, cur, w - 14 - font.width(word + " ")), x + 7 + font.width(word + " "), ly + 1, curColor);
        }
        int bx = x + w - 7 - boxW, by = y + 4 + (mode == ThinkLayout.STACKED ? 11 + 3 : (contentH - boxH) / 2) + 1;
        s.roundRect(bx, by, boxW, boxH, 6f, PanelPalette.fade(pal.s1(), fa), 0, 0f);
        for (int i = 0; i < all.size(); i++) {
            ThinkingPlan.Step step = all.get(i);
            ThinkingLevel l = step.level();
            int dx = bx + padX + i * (dot + gap), dy = by + (boxH - dot) / 2;
            boolean on = l == level;
            boolean hot = inside(mx, my, dx - 1, dy - 1, dot + 2, dot + 2);
            // 原型的 .dt::after:宽高 3→7 走 320 毫秒的弹簧曲线(冲过 7 再回来),颜色走 160
            float t = anim("dot:" + l.id(), on ? 1f : 0f, Ease.T2, Tween.Curve.SPRING, now);
            float size = 3f + 4f * t;
            float onC = anim("dotc:" + l.id(), on ? 1f : 0f, Ease.T1, Tween.Curve.SHEET, now);
            int color = PanelPalette.fade(mix(mix(pal.text3(), pal.text2(), hover("dh:" + l.id(), hot, now)), pal.text(), onC), fa);
            float ox = dx + (dot - size) / 2f, oy = dy + (dot - size) / 2f;
            if (l == ThinkingLevel.AUTO) {
                s.roundRect(ox, oy, size, size, size / 2f, 0, color, Math.max(hp, 1f));
            } else {
                s.roundRect(ox, oy, size, size, size / 2f, color, 0, 0f);
            }
            hits.add(new Hit(dx - 1, dy - 1, dot + 2, dot + 2, () -> view.setThinking(l), levelLabel(step)));
        }
    }

    /**
     * 思考行怎么排:标签与点并排、档名折到第二行、点掉到标签下面。原型的点最多五颗;加上"自动"那一圈之后"思考"这个词
     * 自己就放不下与点并排,这时点排到下一行,不叠在字上。
     */
    private enum ThinkLayout { BESIDE, WRAPPED, STACKED }

    private ThinkLayout thinkLayout(String word, String cur, int w, int boxW) {
        int room = w - 14 - boxW - 4;
        if (font.width(word) > room) return ThinkLayout.STACKED;
        return font.width(word + " " + cur) <= room ? ThinkLayout.BESIDE : ThinkLayout.WRAPPED;
    }

    private static int thinkContentH(ThinkLayout mode) {
        return switch (mode) {
            case BESIDE -> 11;
            case WRAPPED -> 22;
            case STACKED -> 11 + 3 + 11;
        };
    }

    /** 思考行占的高度(含上面的发丝线):原型的 .pthink 上 4、下 5,内容取标签与点里高的那个。 */
    private int thinkHeight(ThinkingPlan plan, ThinkingLevel level, int w) {
        int n = plan.steps().size();
        int boxW = n * 7 + (n - 1) * 2 + 6;
        return 11 + thinkContentH(thinkLayout(I18n.get(ModLanguageData.Keys.GUI_PROVIDERS_THINKING), levelLabel(plan, level), w, boxW));
    }

    /**
     * 她绑的这个型号的思考计划;答案还没回来(或没绑)时只有"自动"。问一次、档案换了再问;答案是这一问自己的答复,
     * 不读库表里"最近一次"。
     */
    private ThinkingPlan planOf(ClientLibraries.Provider cur) {
        if (cur == null || cur.full() == null) return ThinkingPlan.ofSteps(List.of());
        if (!cur.id().equals(previewFor)) {
            previewFor = cur.id();
            preview = null;
            JsonObject body = new JsonObject();
            body.add("draft", ProviderLibrary.profileToJson(cur.full().profile().withApiKey("").withBaseUrl("")));
            body.addProperty("models", false);
            String asked = cur.id();
            ClientCompanions.library().request(LibraryDesk.CATALOG, Libraries.LIST, body,
                    ClientLibraries.catalogReply(answer -> {
                        // 问完之前她换了档案:这份答案不是现在要的
                        if (asked.equals(previewFor)) preview = answer.preview();
                    }));
        }
        return preview == null ? ThinkingPlan.ofSteps(List.of()) : ThinkingPlan.ofSteps(preview.steps());
    }

    private String previewFor;
    private ClientLibraries.Preview preview;

    private static String levelLabel(ThinkingPlan plan, ThinkingLevel level) {
        for (ThinkingPlan.Step step : plan.steps()) {
            if (step.level() == level) return levelLabel(step);
        }
        return levelLabel(ThinkingLevel.AUTO);
    }

    /** 一档的名字:只能开关的型号那一档叫"开"。 */
    private static String levelLabel(ThinkingPlan.Step step) {
        if (step.wire().kind() == ThinkingPlan.Wire.Kind.ON) return I18n.get(ModLanguageData.Keys.GUI_PROVIDERS_THINKING_ON);
        return levelLabel(step.level());
    }

    private static String levelLabel(ThinkingLevel l) {
        return I18n.get(switch (l) {
            case AUTO -> ModLanguageData.Keys.GUI_PROVIDERS_THINKING_AUTO;
            case OFF -> ModLanguageData.Keys.GUI_PROVIDERS_THINKING_OFF;
            case LOW -> ModLanguageData.Keys.GUI_PROVIDERS_EFFORT_LOW;
            case MEDIUM -> ModLanguageData.Keys.GUI_PROVIDERS_EFFORT_MEDIUM;
            case HIGH -> ModLanguageData.Keys.GUI_PROVIDERS_EFFORT_HIGH;
            case MAX -> ModLanguageData.Keys.GUI_PROVIDERS_EFFORT_MAX;
        });
    }

    // ---- 输入 ----

    /** 点击:落在本页画出来的东西上返回 true。后画的先接(胶囊压在对话上面)。 */
    public boolean mouseClicked(double mx, double my, int button) {
        if (host.covered()) return false;
        if (button != 0) return false;
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (h.has(mx, my)) {
                h.run().run();
                return true;
            }
        }
        // 侧栏、资料面板空白处也吞掉点击,不落到后面
        return mx < px + sideW || mx >= px + pw - paneW && paneW > 0.5f;
    }

    /** 滚轮:落在会话列或资料面板上滚它;返回是否吃了。 */
    public boolean mouseScrolled(double mx, double my, double sy) {
        if (host.covered()) return false;
        if (mx < px + sideW && my >= rosterTop && my < rosterBottom) {
            rosterScroll -= (float) sy * ROW_H;
            return true;
        }
        if (paneW > 0.5f && mx >= px + pw - paneW) {
            int max = Math.max(0, paneContent - ph);
            paneScroll = Math.max(0f, Math.min(max, paneScroll - (float) sy * 20f));
            return true;
        }
        return false;
    }

    /** 悬停提示:停在带提示的东西上时给一句。 */
    public void hover(double mx, double my) {
        if (host.covered()) return;
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (h.tip() != null && h.has(mx, my)) {
                host.tip(h.tip(), (int) mx, (int) my);
                return;
            }
        }
    }

    // ---- 小工具 ----

    private static boolean inside(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    /** 按键记着的一个过渡值:第一次见到就在目标上(不从零动起);走 {@code ms} 毫秒、{@code curve};减少动效直接到位。 */
    private float anim(String key, float target, int ms, Tween.Curve curve, long now) {
        Tween t = hovers.computeIfAbsent(key, k -> new Tween(target));
        t.to(target, ClientPrefs.motion(ms), now, curve);
        return t.at(now);
    }

    private float hover(String key, boolean on, long now) {
        Tween t = hovers.computeIfAbsent(key, k -> new Tween(0f));
        t.to(on ? 1f : 0f, ClientPrefs.motion(Ease.T1), now);
        return t.at(now);
    }

    private static int mix(int a, int b, float t) {
        int aa = (int) (((a >>> 24) & 0xFF) + (((b >>> 24) & 0xFF) - ((a >>> 24) & 0xFF)) * t);
        int ar = (int) (((a >> 16) & 0xFF) + (((b >> 16) & 0xFF) - ((a >> 16) & 0xFF)) * t);
        int ag = (int) (((a >> 8) & 0xFF) + (((b >> 8) & 0xFF) - ((a >> 8) & 0xFF)) * t);
        int ab = (int) ((a & 0xFF) + ((b & 0xFF) - (a & 0xFF)) * t);
        return aa << 24 | ar << 16 | ag << 8 | ab;
    }

    /** 文字(不带阴影);透明度太低的不画——原版字体把接近 0 的透明度当不透明。 */
    private void text(IDrawSurface s, String text, int x, int y, int argb) {
        if ((argb >>> 24) < 8) return;
        s.drawText(text, x, y, argb, false);
    }

    /** 贴图标;{@code degrees} 不为 0 时绕图标中心转。透明度太低的不画。 */
    private void icon(GuiGraphics g, IDrawSurface s, String name, int x, int y, int size, int argb, float degrees) {
        if ((argb >>> 24) < 4) return;
        s.drawIcon(name, x, y, size, argb, degrees);
    }
}
