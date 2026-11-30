package com.dwinovo.numen.api.client.ui.part;

import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.NumenStyle;
import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.TextClip;
import com.dwinovo.numen.api.client.ui.frame.Frame;

import java.util.List;

/**
 * 窗口左边那一列分区,照原型的 {@code .snav}:顶上一行粗体的标题,下面一组组"图标 + 名字"的行,选中的那行一层 s2、指着的一层 s1,
 * 组与组之间空一截;整列铺一层 s1,右缘一道发丝线。放不下就滚。只管画与报"点了哪一项",不认识这些项是什么。
 */
public final class SideNav {

    /** 一项:{@code id} 点了报回去,{@code icon} 是图标的名字。 */
    public record Item(String id, String icon, String label) {}

    public interface Listener {
        void picked(String id);
    }

    public static final int WIDTH = 108;
    private static final int PAD_X = 5;
    private static final int PAD_Y = 6;
    private static final int TITLE_H = 21;
    private static final int ROW_H = 18;
    private static final int ROW_GAP = 1;
    private static final int GROUP_GAP = 7;
    private static final int ICON = 9;

    private double scroll;

    /** 这些组全部排开要多高(标题、行、组间的空),给宿主判断这一列放不放得下。 */
    public static int heightFor(List<List<Item>> groups) {
        int h = PAD_Y * 2 + TITLE_H;
        for (int g = 0; g < groups.size(); g++) {
            h += groups.get(g).size() * (ROW_H + ROW_GAP);
            if (g > 0) {
                h += GROUP_GAP;
            }
        }
        return h;
    }

    public void render(Frame f, String title, List<List<Item>> groups, String selected, int x, int y, int w, int h,
                       Listener listener) {
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        s.roundRect(x, y, w, h, 0f, pal.s1(), 0, 0f);
        s.roundRect(x + w - f.hairline(), y, f.hairline(), h, 0f, pal.hair(), 0, 0f);

        int max = Math.max(0, heightFor(groups) - h);
        scroll = Math.max(0, Math.min(scroll, max));
        f.pushClip(x, y, w, h);
        if (max > 0) {
            f.wheel(x, y, w, h, amount -> scroll = Math.max(0, Math.min(scroll - amount * ROW_H, max)));
        }
        int cy = y + PAD_Y - (int) scroll;
        f.text("§l" + TextClip.fit(s, title, w - (PAD_X + 5) * 2), x + PAD_X + 5, NumenStyle.textTop(cy + 3, 11), pal.text());
        cy += TITLE_H;
        for (int g = 0; g < groups.size(); g++) {
            if (g > 0) {
                cy += GROUP_GAP;
            }
            for (Item item : groups.get(g)) {
                row(f, item, item.id().equals(selected), x + PAD_X, cy, w - PAD_X * 2, listener);
                cy += ROW_H + ROW_GAP;
            }
        }
        f.popClip();
    }

    private static void row(Frame f, Item item, boolean on, int x, int y, int w, Listener listener) {
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        float sel = f.hover("nav:on:" + item.id(), on);
        float hv = f.hover("nav:" + item.id(), f.over(x, y, w, ROW_H));
        int fill = NumenStyle.mixColor(PanelPalette.fade(pal.s1(), hv), pal.s2(), sel);
        s.roundRect(x, y, w, ROW_H, NumenStyle.R_BUTTON, fill, 0, 0f);
        int ink = NumenStyle.mixColor(pal.text2(), pal.text(), Math.max(sel, hv));
        f.icon(item.icon(), x + 5, y + (ROW_H - ICON) / 2f, ICON, ink, 0f);
        int tx = x + 5 + ICON + 5;
        f.text(TextClip.fit(s, item.label(), x + w - 4 - tx), tx, NumenStyle.textTop(y, ROW_H), ink);
        f.hit(x, y, w, ROW_H, () -> listener.picked(item.id()));
    }
}
