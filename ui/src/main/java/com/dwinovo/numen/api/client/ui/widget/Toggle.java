package com.dwinovo.numen.api.client.ui.widget;

import com.dwinovo.numen.api.client.ui.Animation;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.NumenStyle;
import com.dwinovo.numen.api.client.ui.NumenTheme;
import com.dwinovo.numen.api.client.ui.PanelPalette;

import java.util.function.Consumer;

/**
 * 开关,照原型的 {@code .set .tog}:22×12 的药丸,关着轨是描边那一档(s3)、钮是面板色带一圈发丝线,开着轨是正文色、钮没有圈;
 * 置灰整个淡到四成。画在控件框的右端、竖直居中,框再大也是这一个大小;滑块位置做趋近动画(时间驱动,不积帧)。
 */
public final class Toggle extends Widget {

    private boolean on;
    private final Consumer<Boolean> onChange;
    private float knobPos;   // 0=左(关) 1=右(开)
    private long lastFrameMs = -1;

    public Toggle(boolean initial, Consumer<Boolean> onChange) {
        this.on = initial;
        this.onChange = onChange;
        this.knobPos = initial ? 1f : 0f;
    }

    public boolean isOn() { return on; }

    public void setOn(boolean value) { this.on = value; }

    @Override
    public void render(IDrawSurface s, NumenTheme.Colors c, int mouseX, int mouseY, long nowMs) {
        // 帧间隔归一化的趋近(约 60fps 每帧 0.35 的速率)。
        float speed = lastFrameMs < 0 ? 1f : Math.min(1f, (nowMs - lastFrameMs) / 16f * 0.35f);
        lastFrameMs = nowMs;
        knobPos = Animation.lerpTo(knobPos, on ? 1f : 0f, speed, 0.01f);

        paint(s, c, x + w - W, y + (h - H) / 2, knobPos, enabled);
    }

    public static final int W = 22;
    public static final int H = 12;
    private static final float KNOB = 9f;

    /** 画一个开关:左上角在 {@code (tx, ty)},{@code knob} 0(关)~1(开)是钮的位置,轨与钮的颜色跟着它走。 */
    public static void paint(IDrawSurface s, NumenTheme.Colors c, int tx, int ty, float knob, boolean enabled) {
        paint(s, c.divider(), c.textPrimary(), c.panelBg(), tx, ty, knob, enabled);
    }

    /**
     * 同一个开关,颜色直接给:{@code off} 是关着的轨(也是关着时钮外那一圈),{@code on} 是开着的轨,{@code face} 是钮。
     * 控件给的是它那套颜色,零件给的是调色表里的 s3、正文色、面板色。
     */
    public static void paint(IDrawSurface s, int off, int on, int face, int tx, int ty, float knob, boolean enabled) {
        if (!enabled) s.pushAlpha(0.4f);
        s.roundRect(tx, ty, W, H, H / 2f, NumenStyle.mixColor(off, on, knob), 0, 0f);
        float pad = (H - KNOB) / 2f;
        int ring = PanelPalette.fade(off, 1f - knob);
        s.roundRect(tx + pad + (W - KNOB - 2 * pad) * knob, ty + pad, KNOB, KNOB, KNOB / 2f, face, ring, s.hairline());
        if (!enabled) s.popAlpha();
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button != 0 || !contains(mx, my) || !enabled) return false;
        on = !on;
        onChange.accept(on);
        return true;
    }
}
