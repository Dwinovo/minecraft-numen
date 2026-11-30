package com.dwinovo.numen.api.client.ui.widget;

import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.NumenStyle;
import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.TextClip;

import java.util.List;
import java.util.function.ToIntFunction;

/**
 * 几选一的分段钮(日间与夜间、权限的三档、同伴的游戏模式)的样子与几何,照原型的 {@code .set .seg}:一圈发丝线里排开几格,
 * 格之间一道发丝线,选中那格是一层淡底加一圈描边的块,滑过去。每格等宽,宽按最长的字给({@link #widthFor}),字不被截。
 *
 * <p>这里只管画与算格子,不记状态:色块滑到哪、点了哪格由用它的那一行管(见 {@code PageKit.segmentRow})。
 */
public final class Segmented {

    private Segmented() {}

    /** 一个分段钮的高。 */
    public static final int H = 15;

    private static final int CELL_PAD = 12;

    /** 分段钮的几种颜色:外框与格线、选中那格的底与描边、三种字(选中、指着、其余)。 */
    public record Inks(int line, int fill, int ring, int on, int hover, int off) {}

    /** 这几个字排成分段钮需要的宽:每格取最宽的字加内边距,再加两侧描边。 */
    public static int widthFor(List<String> labels, ToIntFunction<String> textWidth) {
        int cell = labels.stream().mapToInt(textWidth).max().orElse(0) + CELL_PAD;
        return cell * labels.size() + 2;
    }

    /** 宽 {@code w} 的分段钮里每格多宽。 */
    public static int cellWidth(int w, int cells) {
        return (w - 2) / cells;
    }

    /** 从 {@code x} 起、宽 {@code w}、共 {@code cells} 格的分段钮,第 {@code i} 格的左缘。 */
    public static int cellLeft(int x, int w, int cells, int i) {
        return x + 1 + i * cellWidth(w, cells);
    }

    /** 横坐标 {@code mx} 落在从 {@code x} 起、宽 {@code w}、共 {@code cells} 格的分段钮的第几格。 */
    public static int cellAt(int x, int w, int cells, double mx) {
        return Math.max(0, Math.min(cells - 1, (int) (mx - x - 1) / cellWidth(w, cells)));
    }

    /**
     * 画一个分段钮。{@code knob} 是色块的位置(格数,可以是小数),{@code hovered} 是指着的那格(没有是 -1),
     * {@code tones} 是每格选中时的状态色(中性的给 {@code null})。
     */
    public static void paint(IDrawSurface s, Inks k, int[] tones, List<String> labels, int x, int y, int w, int h,
                             float knob, int hovered) {
        float hp = s.hairline();
        float r = NumenStyle.R_CONTROL;
        s.roundRect(x, y, w, h, r, 0, k.line(), hp);
        int cell = cellWidth(w, labels.size());
        for (int i = 1; i < labels.size(); i++) {
            s.roundRect(x + 1 + i * cell, y, hp, h, 0f, k.line(), 0, 0f);
        }
        int at = Math.max(0, Math.min(labels.size() - 1, Math.round(knob)));
        // 选中的那格:一层淡底加一圈描边;给了状态色的(权限的允许、询问、拒绝)用那一格的颜色
        int fill = tones == null ? k.fill() : PanelPalette.fade(tones[at], 0.14f);
        int ring = tones == null ? k.ring() : PanelPalette.fade(tones[at], 0.7f);
        s.roundRect(x + 1 + knob * cell, y, cell, h, r, fill, ring, hp);
        for (int i = 0; i < labels.size(); i++) {
            String text = TextClip.fit(s, labels.get(i), cell - 4);
            boolean on = Math.abs(i - knob) < 0.5f;
            int ink = on ? (tones == null ? k.on() : tones[i]) : i == hovered ? k.hover() : k.off();
            s.drawText(text, x + 1 + i * cell + (cell - s.textWidth(text)) / 2, y + (h - s.lineHeight()) / 2 + 1, ink, false);
        }
    }
}
