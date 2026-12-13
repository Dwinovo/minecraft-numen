package com.dwinovo.numen.api.client.screen;

import com.dwinovo.numen.api.client.ui.mc.GuiAlpha;

import com.dwinovo.numen.api.client.ui.Anim;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.NumenStyle;
import com.dwinovo.numen.api.client.ui.NumenTheme;
import com.dwinovo.numen.api.client.ui.mc.McDrawSurface;
import com.dwinovo.numen.api.client.ui.mc.Sprites;
import com.dwinovo.numen.api.client.ui.widget.UiRoot;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.List;

/**
 * 弹出菜单(原型的 .pop):一张不透明的面(面板色、一圈发丝线),一列"图标 + 字",指着的那行一层 s1;危险的那项标红放最下面,前面一道分隔线。
 * 走 {@link UiRoot} 的浮层通道——开着时点外面、按 Esc 都是收起,背后什么都不接。
 *
 * <p>动效照 Telegram 的 PanelAnimation:200ms 里从锚住的那个角长开,宽从一半、高从三成长满,
 * 同时淡入;收起是 150ms 淡出。收起后浮层通道已经放手,淡出那几帧由通道的退场({@link #renderLeaving})画。
 */
public final class PopupMenu implements UiRoot.Overlay {

    /**
     * 一项;{@link #SEPARATOR} 是分隔线。{@code icon} 为 null 的没有图标:菜单里有别的项带图标时那一格空着、字对齐,一项都不带时字贴左。
     * {@code danger} = 红字红图标(删、遣散这类回不去的);{@code picked} = 几选一里此刻选中的那一项,字是主色、右端一个勾。
     */
    public record Item(String icon, String label, boolean danger, boolean picked, Runnable action) {

        public Item(String icon, String label, boolean danger, Runnable action) {
            this(icon, label, danger, false, action);
        }

        /** 几选一里的一项。 */
        public static Item choice(String label, boolean picked, Runnable action) {
            return new Item(null, label, false, picked, action);
        }
    }

    public static final Item SEPARATOR = new Item(null, null, false, null);

    private static final int SHOW_MS = 200;
    private static final int HIDE_MS = 150;
    private static final int ROW_H = 17;
    private static final int SEP_H = 5;
    private static final int PAD_V = 3;
    private static final int PAD_L = 7;
    private static final int PAD_R = 12;
    private static final int ICON_GAP = 6;
    private static final int MIN_W = 96;

    private final Font font;
    private UiRoot root;
    private List<Item> items = List.of();
    private int anchor, top, w, h;
    /** 这张菜单里有没有带图标的项、有没有选中的项:各决定左边留不留图标那一格、右边留不留勾那一格。 */
    private boolean icons, marks;
    /** true = 挂在锚点往右下长(☰ 在左上角);false = 往左下长(⋮ 在右上角)。 */
    private boolean growRight;
    private boolean open;
    private long openedAt, closedAt;

    public PopupMenu(Font font) {
        this.font = font;
    }

    /** 挂在 {@code (anchor, top)}:{@code growRight} 往右下长开,否则往左下。 */
    public void open(UiRoot root, List<Item> items, int anchor, int top, boolean growRight) {
        open(root, items, anchor, top, growRight, MIN_W);
    }

    /** 同上,至少 {@code minWidth} 宽(贴着一行开的菜单和那一行一样宽)。 */
    public void open(UiRoot root, List<Item> items, int anchor, int top, boolean growRight, int minWidth) {
        this.root = root;
        this.items = items;
        this.anchor = anchor;
        this.top = top;
        this.growRight = growRight;
        int labelW = 0;
        int hh = PAD_V * 2;
        icons = false;
        marks = false;
        for (Item it : items) {
            if (it == SEPARATOR) {
                hh += SEP_H;
            } else {
                labelW = Math.max(labelW, font.width(it.label()));
                hh += ROW_H;
                icons |= it.icon() != null;
                marks |= it.picked();
            }
        }
        w = Math.max(minWidth, labelX() + labelW + (marks ? ICON_GAP + Sprites.SIZE + PAD_L : PAD_R));
        h = hh;
        open = true;
        openedAt = System.currentTimeMillis();
        root.openOverlay(this);
    }

    public boolean isOpen() {
        return open;
    }

    /** 刚收起、还在淡出:浮层通道不再给它事件,淡出那几帧照画。 */
    @Override
    public boolean renderLeaving(IDrawSurface s, NumenTheme.Colors c, long nowMs) {
        long now = System.currentTimeMillis();
        if (now - closedAt >= HIDE_MS) return false;
        draw(((McDrawSurface) s).graphics(), Integer.MIN_VALUE, Integer.MIN_VALUE, now, false);
        return true;
    }

    @Override
    public void renderOverlay(IDrawSurface s, NumenTheme.Colors c, int mouseX, int mouseY, long nowMs) {
        draw(((McDrawSurface) s).graphics(), mouseX, mouseY, System.currentTimeMillis(), true);
    }

    private void draw(GuiGraphicsExtractor g, int mouseX, int mouseY, long now, boolean live) {
        float alpha;
        int cw = w, ch = h;
        if (live) {
            float p = Math.min(1f, (now - openedAt) / (float) SHOW_MS);
            cw = Math.round(w * (0.5f + 0.5f * Anim.easeOutCubic(Math.min(1f, p / 0.6f))));
            ch = Math.round(h * (0.3f + 0.7f * Anim.easeOutCubic(Math.min(1f, p / 0.9f))));
            alpha = 0.2f + 0.8f * Math.min(1f, p / 0.3f);
        } else {
            alpha = 1f - (now - closedAt) / (float) HIDE_MS;
        }
        NumenTheme.Colors c = com.dwinovo.numen.api.client.screen.settings.HostThemeColors.current();
        McDrawSurface s = new McDrawSurface(g, font);
        int x = growRight ? anchor : anchor - cw;
        GuiAlpha.set(Math.max(0.05f, alpha));
        NumenStyle.surface(s, x, top, cw, ch, c.panelBg(), c.divider());
        com.dwinovo.numen.api.client.ui.mc.Scissors.enable(g, x + 1, top + 1, x + cw - 1, top + ch - 1);
        int left = left();
        int y = top + PAD_V;
        for (Item it : items) {
            if (it == SEPARATOR) {
                s.roundRect(left + PAD_V, y + SEP_H / 2f, w - PAD_V * 2, s.hairline(), 0f, c.divider(), 0, 0f);
                y += SEP_H;
                continue;
            }
            boolean hot = live && alpha >= 1f && mouseX >= left && mouseX < left + w && mouseY >= y && mouseY < y + ROW_H;
            if (hot) s.roundRect(left + PAD_V, y, w - PAD_V * 2, ROW_H, NumenStyle.R_BUTTON, c.sectionBg(), 0, 0f);
            int ink = it.danger() ? c.danger() : hot || it.picked() ? c.textPrimary() : c.textSecondary();
            int iconY = y + (ROW_H - Sprites.SIZE) / 2;
            if (it.icon() != null) Sprites.draw(g, it.icon(), left + PAD_L, iconY, Sprites.SIZE, ink);
            Nb.text(g, font, it.label(), left + labelX(), NumenStyle.textTop(y, ROW_H), ink);
            if (it.picked()) Sprites.draw(g, Sprites.CHECK, left + w - PAD_L - Sprites.SIZE, iconY, Sprites.SIZE, c.accent());
            y += ROW_H;
        }
        g.disableScissor();
        GuiAlpha.set(1f);
    }

    /** 字从菜单左缘往里多少开始:有带图标的项就让出图标那一格。 */
    private int labelX() {
        return PAD_L + (icons ? Sprites.SIZE + ICON_GAP : 0);
    }

    /** 长满时的左缘。 */
    private int left() {
        return growRight ? anchor : anchor - w;
    }

    @Override
    public boolean overlayClicked(double mx, double my, int button) {
        if (mx < left() || mx >= left() + w || my < top || my >= top + h) return false;   // 外面:浮层通道收起
        int y = top + PAD_V;
        for (Item it : items) {
            int ih = it == SEPARATOR ? SEP_H : ROW_H;
            if (it != SEPARATOR && my >= y && my < y + ih) {
                // 先收起再做:这一项可能开确认卡,确认卡也走同一条浮层通道
                root.closeOverlay(this);
                closeOverlay();
                it.action().run();
                return true;
            }
            y += ih;
        }
        return true;   // 菜单里的空处、分隔线:吞掉,不收
    }

    @Override
    public void closeOverlay() {
        if (!open) return;
        open = false;
        closedAt = System.currentTimeMillis();
    }
}
