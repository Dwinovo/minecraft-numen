package com.dwinovo.numen.api.client.ui.widget;

import com.dwinovo.numen.api.client.ui.Animation;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.NumenStyle;
import com.dwinovo.numen.api.client.ui.NumenTheme;
import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.TextClip;

import java.util.List;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import java.util.function.ToIntFunction;

/**
 * 几选一的分段钮(日间与夜间、权限的三档、同伴的游戏模式),照原型的 {@code .set .seg}:一圈发丝线里排开几格,格之间一道发丝线,
 * 选中那格是一层淡底加一圈描边的块,滑过去。
 * 点哪格,色块当场滑向哪格并通知 {@code onPick};{@code current} 是别处说的"现在该选哪格"(服务端存的模式、
 * 表单草稿),它变了色块也跟着滑——点完服务端还没答复的这一个来回里,界面不卡着旧样子。
 *
 * <p>每格等宽,宽按最长的字给({@link #widthFor}),字不被截。样子只在 {@link #paint} 里定一份:这个控件与
 * 页上直接画的那一行(见 {@code PageKit.segmentRow})画的是同一个。
 */
public final class Segmented extends Widget {

    /** 一个分段钮的高。 */
    public static final int H = 15;

    private static final int CELL_PAD = 12;

    /** 分段钮的几种颜色:外框与格线、选中那格的底与描边、三种字(选中、指着、其余)。 */
    public record Inks(int line, int fill, int ring, int on, int hover, int off) {

        public static Inks of(NumenTheme.Colors c) {
            return new Inks(c.divider(), c.hover(), c.textMuted(), c.textPrimary(), c.textSecondary(), c.textMuted());
        }
    }

    private final List<String> labels;
    private final IntSupplier current;
    private final IntConsumer onPick;
    /** 色块此刻的位置(格数,可以是小数);还没画过是 -1。 */
    private float knob = -1;
    /** 色块要去的格。 */
    private int shown = -1;
    private int lastCurrent = -1;
    private long lastMs = -1;
    private int[] tones;

    public Segmented(List<String> labels, IntSupplier current, IntConsumer onPick) {
        this.labels = labels;
        this.current = current;
        this.onPick = onPick;
    }

    /** 每格选中时各用各的颜色(与格数一样长);不给就是中性的。 */
    public Segmented tones(int... argb) {
        this.tones = argb;
        return this;
    }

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

    @Override
    public void render(IDrawSurface s, NumenTheme.Colors c, int mouseX, int mouseY, long nowMs) {
        int now = current.getAsInt();
        if (now != lastCurrent) {
            lastCurrent = now;
            shown = now;
        }
        long dt = lastMs < 0 ? 16 : nowMs - lastMs;
        lastMs = nowMs;
        knob = knob < 0 ? shown : Animation.lerpTo(knob, shown, Math.min(1f, dt / 16f * 0.35f), 0.01f);
        int hovered = enabled && contains(mouseX, mouseY) ? cellAt(x, w, labels.size(), mouseX) : -1;
        paint(s, Inks.of(c), tones, labels, x, y, w, h, knob, hovered);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button != 0 || !enabled || !contains(mx, my)) {
            return false;
        }
        int pick = cellAt(x, w, labels.size(), mx);
        shown = pick;
        onPick.accept(pick);
        return true;
    }
}
