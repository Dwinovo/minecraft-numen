package com.dwinovo.numen.api.client.ui.part;

import com.dwinovo.numen.api.client.ui.Ease;
import com.dwinovo.numen.api.client.ui.NumenStyle;
import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.TextClip;
import com.dwinovo.numen.api.client.ui.Tween;
import com.dwinovo.numen.api.client.ui.frame.Frame;

import java.util.List;
import java.util.function.IntConsumer;

/** 浏览页的页签、图标与行。行尾动作和整行有各自的命中区。 */
public final class BrowseKit {
    private BrowseKit() {}

    public static final int ROW_H = 44;
    public static final int ACTION = 21;
    private static final int FILE_H = 16;
    private static final int INDENT = 15;

    public static void tabs(Frame f, String key, int x, int y, int w, int h, List<String> labels,
                            int selected, IntConsumer pick) {
        int count = labels.size();
        int textWidth = labels.stream().mapToInt(f.surface()::textWidth).sum();
        int width = Math.min(w, textWidth + 20 * count);
        int padding = (width - textWidth) / count;
        int left = x;
        for (int i = 0; i < count; i++) {
            String label = labels.get(i);
            int cell = padding >= 8 ? f.surface().textWidth(label) + padding : width / count;
            String text = TextClip.fit(f.surface(), label, cell - 4);
            boolean active = selected == i;
            float hover = f.hover(key + i, f.over(left, y, cell, h));
            int ink = active ? f.pal().accent() : NumenStyle.mixColor(f.pal().text2(), f.pal().text(), hover);
            int tw = f.surface().textWidth(text);
            f.text(text, left + (cell - tw) / 2, NumenStyle.textTop(y, h), ink);
            if (active) {
                float line = f.anim(key + ":line", left - x + (cell - tw) / 2f, Ease.T2, Tween.Curve.SHEET);
                float length = f.anim(key + ":width", tw, Ease.T2, Tween.Curve.SHEET);
                f.surface().roundRect(x + line - 2, y + h - 2, length + 4, 2, 1, ink, 0, 0);
            }
            int index = i;
            if (!active) f.hit(left, y, cell, h, () -> pick.accept(index), text.equals(label) ? null : label);
            left += cell;
        }
    }

    public static void badge(Frame f, int x, int y, int size, String icon, int ink, boolean circle) {
        f.surface().roundRect(x, y, size, size, size * (circle ? .5f : .26f), PanelPalette.fade(ink, .11f), 0, 0);
        int pad = size / 4;
        f.icon(icon, x + pad, y + pad, size - 2 * pad, ink, 0);
    }

    public static void centered(Frame f, int x, int y, int w, int h, String text, int ink) {
        String label = TextClip.fit(f.surface(), text, w);
        f.text(label, x + (w - f.surface().textWidth(label)) / 2, NumenStyle.textTop(y, h), ink);
    }

    public static void spinner(Frame f, int x, int y, int size) {
        f.icon("spinner", x, y, size, f.pal().accent(), f.reducedMotion() ? 0 : (f.now() % 960) * .375f);
    }

    public static void row(Frame f, String key, int x, int y, int w, String icon, int ink, String title,
                           String author, String summary, boolean divider, Runnable open) {
        int content = w - ACTION - 44;
        float hover = f.hover(key, open != null && f.over(x - 5, y, w + 10, ROW_H));
        f.surface().roundRect(x - 5, y + 1, w + 10, ROW_H - 2, 5, PanelPalette.fade(f.pal().s1(), hover), 0, 0);
        badge(f, x, y + (ROW_H - 28) / 2, 28, icon, ink, false);
        int tx = x + 36;
        if (divider) f.surface().roundRect(tx, y, w - 36, f.hairline(), 0, f.pal().hair(), 0, 0);
        String name = TextClip.fit(f.surface(), "§l" + title, content);
        int by = f.surface().textWidth(name) + 6;
        int top = NumenStyle.textTop(y + 9, 12);
        f.text(name, tx, top, f.pal().text());
        if (content - by > 20) {
            f.surface().roundRect(tx + by, y + 14, 2, 2, 1, f.pal().text3(), 0, 0);
            f.text(TextClip.fit(f.surface(), author, content - by - 7), tx + by + 7, top, f.pal().text2());
        }
        f.text(TextClip.fit(f.surface(), summary, content), tx, top + 13, f.pal().text2());
        if (open != null) f.hit(x - 5, y, w - ACTION + 4, ROW_H, open);
    }

    /** 清单按目录分段,保留原顺序。 */
    public static int folder(Frame f, int x, int y, int w, String path) {
        String label = TextClip.fit(f.surface(), path, w - INDENT);
        f.icon("folder", x, y + (FILE_H - 10) / 2, 10, f.pal().text2(), 0);
        f.text(label, x + INDENT, NumenStyle.textTop(y, FILE_H), f.pal().text2());
        if (!label.equals(path)) f.tip(x, y, w, FILE_H, path);
        return FILE_H;
    }

    /** 文件名和大小各占一列。尽量保留扩展名,整行悬停可看完整路径。 */
    public static int file(Frame f, int x, int y, int w, String folder, String name, int bytes) {
        var s = f.surface();
        int left = folder.isEmpty() ? x : x + INDENT;
        String size = bytes + " B";
        int right = x + w - s.textWidth(size);
        int top = NumenStyle.textTop(y, FILE_H);
        f.text(TextClip.fileName(s, name, right - left - 8), left, top, f.pal().text());
        f.text(size, right, top, f.pal().text2());
        f.tip(x, y, w, FILE_H, folder + name);
        return FILE_H;
    }

    public static void action(Frame f, String key, int x, int y, String icon, int ink, String tip, Runnable run) {
        float hover = f.hover(key, run != null && f.over(x, y, ACTION, ACTION));
        f.surface().roundRect(x, y, ACTION, ACTION, 5, PanelPalette.fade(ink, .09f + .12f * hover), 0, 0);
        f.icon(icon, x + 5, y + 5, ACTION - 10, ink, 0);
        if (run != null) f.hit(x, y, ACTION, ACTION, run, tip);
    }
}
