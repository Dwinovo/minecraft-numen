package com.dwinovo.numen.api.client.ui.widget;

import com.dwinovo.numen.api.client.ui.NumenStyle;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.NumenTheme;

import java.util.function.DoubleConsumer;
import java.util.function.DoubleFunction;

/**
 * 滑条,照原型的 {@code .set .rng}:3 高的轨(s3),走过的一段是正文色,钮是 11 的圆——面板色的底、一圈正文色。
 * 值域 [min,max],可选步进吸附;标签格式由调用方注入(温度/0.1 步进等)。
 */
public final class Slider extends Widget {

    private final double min, max, step;
    private double value;
    private final DoubleConsumer onChange;
    private final DoubleFunction<String> labelFn;
    private boolean dragging;
    private static final float TRACK_H = 3f;
    private static final float KNOB = 11f;

    /** @param step ≤0 = 连续无步进 */
    public Slider(double min, double max, double step, double initial,
                  DoubleConsumer onChange, DoubleFunction<String> labelFn) {
        this.min = min;
        this.max = max;
        this.step = step;
        this.value = clampSnap(initial);
        this.onChange = onChange;
        this.labelFn = labelFn;
    }

    public double value() { return value; }

    public void setValue(double v) { value = clampSnap(v); }

    @Override
    public void render(IDrawSurface s, NumenTheme.Colors c, int mouseX, int mouseY, long nowMs) {
        float trackY = y + h / 2f - TRACK_H / 2f;
        float fillW = (float) ((value - min) / (max - min) * w);
        if (!enabled) s.pushAlpha(0.4f);
        s.roundRect(x, trackY, w, TRACK_H, TRACK_H / 2f, c.divider(), 0, 0f);
        s.roundRect(x, trackY, fillW, TRACK_H, TRACK_H / 2f, c.textPrimary(), 0, 0f);
        s.roundRect(x + fillW - KNOB / 2f, y + h / 2f - KNOB / 2f, KNOB, KNOB, KNOB / 2f, c.panelBg(), c.textPrimary(), 1.3f);
        if (!enabled) s.popAlpha();
        String label = labelFn.apply(value);
        s.drawText(label, x + w + 6, NumenStyle.textTop(y, h), c.textSecondary(), false);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button != 0 || !contains(mx, my) || !enabled) return false;
        dragging = true;
        updateFromMouse(mx);
        return true;
    }

    @Override
    public boolean mouseDragged(double mx, double my, double dx, double dy) {
        if (!dragging) return false;
        updateFromMouse(mx);
        return true;
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        if (!dragging) return false;
        dragging = false;
        return true;
    }

    private void updateFromMouse(double mx) {
        double ratio = (mx - x) / w;
        double next = clampSnap(min + ratio * (max - min));
        if (next != value) {
            value = next;
            onChange.accept(value);
        }
    }

    private double clampSnap(double v) {
        v = Math.max(min, Math.min(max, v));
        if (step > 0) v = min + Math.round((v - min) / step) * step;
        return Math.max(min, Math.min(max, v));
    }
}
