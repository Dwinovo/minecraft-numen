package com.dwinovo.numen.api.client.ui.frame;

import com.dwinovo.numen.api.client.ui.Ease;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.Tween;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.DoubleConsumer;
import java.util.function.IntUnaryOperator;

/**
 * 一帧的交互上下文:零件画的时候拿着它,画在哪就在哪登记"这里能点""这里能滚",问"指针在不在这块上",要一个按名字记着的过渡值。
 * 屏幕层把点击、滚轮、求提示交回给它。所以"哪里能点"与"画在哪里"只写一处。
 *
 * <p>对象跨帧活着(过渡值要记着),每帧 {@link #begin} 一次:换上这一帧的画布、调色表、指针与时刻,清掉上一帧登记的交互。
 * 被别的东西盖住的页用不带指针的 {@link #begin(IDrawSurface, PanelPalette, long)}:它照常画,但什么都不算被指着。
 *
 * <p>后登记的在上面:点击、滚轮、提示都从最后登记的往前找。登记时按当前的裁剪框裁({@link #pushClip}),露在裁剪框外面的那一截不接指针。
 */
public final class Frame {

    private record Hit(int x, int y, int w, int h, Runnable run, String tip) {
        boolean has(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    private record Wheel(int x, int y, int w, int h, DoubleConsumer scroll) {
        boolean has(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    private static final int NO_POINTER = Integer.MIN_VALUE;

    private final IntUnaryOperator motion;
    private final List<Hit> hits = new ArrayList<>();
    private final List<Wheel> wheels = new ArrayList<>();
    private final Map<String, Tween> tweens = new HashMap<>();
    /** 裁剪框的栈,每一层已经与外面那层取过交:{x0, y0, x1, y1}。 */
    private final List<int[]> clips = new ArrayList<>();
    private IDrawSurface surface;
    private PanelPalette palette;
    private int mouseX = NO_POINTER, mouseY = NO_POINTER;
    private long now;

    /**
     * @param motion 过渡时长的换算:给名义上的毫秒数,返回这台机器上真走多久(减少动效时是 0)
     */
    public Frame(IntUnaryOperator motion) {
        this.motion = motion;
    }

    /** 开一帧,没有指针:这一帧画出来的东西都不算被指着。 */
    public void begin(IDrawSurface surface, PanelPalette palette, long nowMs) {
        begin(surface, palette, NO_POINTER, NO_POINTER, nowMs);
    }

    /** 开一帧:清掉上一帧登记的交互。 */
    public void begin(IDrawSurface surface, PanelPalette palette, int mouseX, int mouseY, long nowMs) {
        this.surface = surface;
        this.palette = palette;
        this.mouseX = mouseX;
        this.mouseY = mouseY;
        this.now = nowMs;
        hits.clear();
        wheels.clear();
        clips.clear();
    }

    public IDrawSurface surface() {
        return surface;
    }

    public PanelPalette pal() {
        return palette;
    }

    public long now() {
        return now;
    }

    public float hairline() {
        return surface.hairline();
    }

    /** 名义上 {@code nominalMs} 毫秒的过渡在这台机器上走多久。 */
    public int ms(int nominalMs) {
        return motion.applyAsInt(nominalMs);
    }

    /** 减少动效开着:过渡一概直接到位。 */
    public boolean reducedMotion() {
        return motion.applyAsInt(1) == 0;
    }

    // ---- 裁剪 ----

    /** 之后画的与登记的都裁到这个矩形里(与外面的裁剪框取交),到对应的 {@link #popClip}。 */
    public void pushClip(int x, int y, int w, int h) {
        int x0 = x, y0 = y, x1 = x + w, y1 = y + h;
        if (!clips.isEmpty()) {
            int[] outer = clips.get(clips.size() - 1);
            x0 = Math.max(x0, outer[0]);
            y0 = Math.max(y0, outer[1]);
            x1 = Math.min(x1, outer[2]);
            y1 = Math.min(y1, outer[3]);
        }
        clips.add(new int[] {x0, y0, x1, y1});
        surface.pushScissor(x, y, w, h);
    }

    public void popClip() {
        clips.remove(clips.size() - 1);
        surface.popScissor();
    }

    // ---- 指针 ----

    /** 指针此刻在不在这个矩形上(裁剪框外面的不算)。 */
    public boolean over(int x, int y, int w, int h) {
        if (mouseX < x || mouseX >= x + w || mouseY < y || mouseY >= y + h) return false;
        if (clips.isEmpty()) return true;
        int[] c = clips.get(clips.size() - 1);
        return mouseX >= c[0] && mouseX < c[2] && mouseY >= c[1] && mouseY < c[3];
    }

    /** 指针的位置;这一帧没有指针时两个数都落在任何矩形之外。 */
    public int mouseX() {
        return mouseX;
    }

    public int mouseY() {
        return mouseY;
    }

    // ---- 登记 ----

    /** 这个矩形能点:点了做 {@code run}。{@code run} 为 null 不登记。 */
    public void hit(int x, int y, int w, int h, Runnable run) {
        hit(x, y, w, h, run, null);
    }

    /** 能点,指针停在上面时有一句提示({@code tip} 为 null 就没有)。 */
    public void hit(int x, int y, int w, int h, Runnable run, String tip) {
        if (run == null) return;
        int[] r = clipped(x, y, w, h);
        if (r != null) hits.add(new Hit(r[0], r[1], r[2], r[3], run, tip));
    }

    /** 这个矩形点了不做事,指针停在上面时有一句提示(置灰的一行说它为什么不能动)。 */
    public void tip(int x, int y, int w, int h, String tip) {
        hit(x, y, w, h, () -> { }, tip);
    }

    /** 这个矩形能滚:滚轮在它上面转时把转的格数交给 {@code scroll}(往上为正)。 */
    public void wheel(int x, int y, int w, int h, DoubleConsumer scroll) {
        int[] r = clipped(x, y, w, h);
        if (r != null) wheels.add(new Wheel(r[0], r[1], r[2], r[3], scroll));
    }

    /** 按当前裁剪框裁过的 {x, y, w, h};整个在外面返回 null。 */
    private int[] clipped(int x, int y, int w, int h) {
        if (clips.isEmpty()) return new int[] {x, y, w, h};
        int[] c = clips.get(clips.size() - 1);
        int x0 = Math.max(x, c[0]), y0 = Math.max(y, c[1]);
        int x1 = Math.min(x + w, c[2]), y1 = Math.min(y + h, c[3]);
        return x1 <= x0 || y1 <= y0 ? null : new int[] {x0, y0, x1 - x0, y1 - y0};
    }

    // ---- 过渡 ----

    /** 悬停进度 0..1:按 {@code key} 各记各的,从 0 起,走 {@link Ease#T1}。 */
    public float hover(String key, boolean on) {
        Tween t = tweens.computeIfAbsent(key, k -> new Tween(0f));
        t.to(on ? 1f : 0f, ms(Ease.T1), now);
        return t.at(now);
    }

    /** 按 {@code key} 记着的一个朝 {@code target} 走的值:第一次见到就在目标上(不从零动起),之后目标变了走 {@code nominalMs} 毫秒。 */
    public float anim(String key, float target, int nominalMs, Tween.Curve curve) {
        Tween t = tweens.computeIfAbsent(key, k -> new Tween(target));
        t.to(target, ms(nominalMs), now, curve);
        return t.at(now);
    }

    /** 记着的过渡值都忘掉(换了内容:新内容的每样东西从它自己的目标上起)。 */
    public void forget() {
        tweens.clear();
    }

    // ---- 画的两个小规矩 ----

    /** 文字(不带阴影);淡到快看不见的不画——原版字体把接近 0 的不透明度当不透明。 */
    public void text(String text, int x, int y, int argb) {
        if ((argb >>> 24) >= 8) surface.drawText(text, x, y, argb, false);
    }

    /** 图标;{@code degrees} 不为 0 时绕中心转。淡到快看不见的不画。 */
    public void icon(String name, float x, float y, float size, int argb, float degrees) {
        if ((argb >>> 24) >= 4) surface.drawIcon(name, x, y, size, argb, degrees);
    }

    // ---- 屏幕层交回来的输入 ----

    /** 点在这一帧登记的某处上就做它的事并返回 true。 */
    public boolean click(double x, double y) {
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (h.has(x, y)) {
                h.run.run();
                return true;
            }
        }
        return false;
    }

    /** 滚轮在这一帧登记的某处上转就交给它并返回 true。 */
    public boolean scroll(double x, double y, double amount) {
        for (int i = wheels.size() - 1; i >= 0; i--) {
            Wheel w = wheels.get(i);
            if (w.has(x, y)) {
                w.scroll.accept(amount);
                return true;
            }
        }
        return false;
    }

    /** 这一点上最上面那句提示;没有返回 null。 */
    public String tipAt(double x, double y) {
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (h.tip != null && h.has(x, y)) return h.tip;
        }
        return null;
    }
}
