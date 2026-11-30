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
 * <p>竖着的线一共"格数加一"道:外框的左右两边和格之间的那几道,等距排开({@link #lineX})。一格就是相邻两道线连同它们之间;
 * 选中的块正好是一格,它的描边压在那一格的四条边上——两头的格压着外框(连圆角),中间的格压着两道格线(直角)。
 * 外框、格线、块都按这一套线位画,不各算各的。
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

    /** 这几个字排成分段钮需要的宽:每格取最宽的字加内边距,再留出两头的线。 */
    public static int widthFor(List<String> labels, ToIntFunction<String> textWidth) {
        int cell = labels.stream().mapToInt(textWidth).max().orElse(0) + CELL_PAD;
        return cell * labels.size() + 2;
    }

    /**
     * 从 {@code x} 起、宽 {@code w}、共 {@code cells} 格的分段钮,第 {@code i} 格接点击的左缘(整单位);
     * {@code i} 给格数就是整个钮的右缘,相邻两个之间是一格的可点处。
     */
    public static int cellLeft(int x, int w, int cells, int i) {
        return x + i * w / cells;
    }

    /** 横坐标 {@code mx} 落在第几格的可点处(两头以外的算两头那格)。 */
    public static int cellAt(int x, int w, int cells, double mx) {
        for (int i = cells - 1; i > 0; i--) {
            if (mx >= cellLeft(x, w, cells, i)) return i;
        }
        return 0;
    }

    /**
     * 第 {@code i} 道竖线的左缘:0 是外框左边那道,{@code cells} 是外框右边那道,中间是格线;线宽 {@code hp}。
     * {@code i} 可以是小数(色块滑到一半)。
     */
    static float lineX(float x, float w, int cells, float i, float hp) {
        return x + i * (w - hp) / cells;
    }

    /**
     * 画一个分段钮。{@code knob} 是色块的位置(格数,可以是小数),{@code hovered} 是指着的那格(没有是 -1),
     * {@code tones} 是每格选中时的状态色(中性的给 {@code null})。
     */
    public static void paint(IDrawSurface s, Inks k, int[] tones, List<String> labels, int x, int y, int w, int h,
                             float knob, int hovered) {
        float hp = s.hairline();
        float r = NumenStyle.R_CONTROL;
        int cells = labels.size();
        s.roundRect(x, y, w, h, r, 0, k.line(), hp);
        // 格线夹在外框上下两条边之间,不压着它们
        for (int i = 1; i < cells; i++) {
            s.roundRect(lineX(x, w, cells, i, hp), y + hp, hp, h - 2 * hp, 0f, k.line(), 0, 0f);
        }
        int at = Math.max(0, Math.min(cells - 1, Math.round(knob)));
        // 选中的那格:一层淡底加一圈描边;给了状态色的(权限的允许、询问、拒绝)用那一格的颜色
        int fill = tones == null ? k.fill() : PanelPalette.fade(tones[at], 0.14f);
        int ring = tones == null ? k.ring() : PanelPalette.fade(tones[at], 0.7f);
        // 块从这一格左边那道线的左缘到右边那道线的右缘;挨着外框的那一侧跟着外框圆,滑离两头时收成直角
        float left = lineX(x, w, cells, knob, hp), right = lineX(x, w, cells, knob + 1, hp) + hp;
        float rl = r * Math.max(0f, Math.min(1f, 1f - knob)), rr = r * Math.max(0f, Math.min(1f, knob - (cells - 2)));
        s.roundRect(left, y, right - left, h, rl, rr, rr, rl, fill, ring, hp);
        float pitch = (w - hp) / cells;
        for (int i = 0; i < cells; i++) {
            String text = TextClip.fit(s, labels.get(i), (int) pitch - 4);
            boolean on = Math.abs(i - knob) < 0.5f;
            int ink = on ? (tones == null ? k.on() : tones[i]) : i == hovered ? k.hover() : k.off();
            float mid = lineX(x, w, cells, i + 0.5f, hp) + hp / 2f;
            s.drawText(text, Math.round(mid - s.textWidth(text) / 2f), y + (h - s.lineHeight()) / 2 + 1, ink, false);
        }
    }
}
