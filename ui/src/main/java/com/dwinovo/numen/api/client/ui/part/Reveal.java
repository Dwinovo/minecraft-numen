package com.dwinovo.numen.api.client.ui.part;

import com.dwinovo.numen.api.client.ui.Ease;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.Tween;
import com.dwinovo.numen.api.client.ui.frame.Frame;

/**
 * 浮在世界上的小件(快捷输入、按住说话)出现与收起的那一下,照原型的 {@code #quick,#ptt}:收着时看不见、往下偏 6、缩到 0.94;
 * 出现时淡入,带着弹簧回到原位原大,收起反着走。缩放的轴是小件底边的中点。
 *
 * <p>小件照自己平时的坐标画,夹在 {@link #push} 与 {@link #pop} 之间;每帧先用 {@link #to} 说此刻该不该在。
 */
public final class Reveal {

    private static final float RISE = 6f;
    private static final float SCALE_HIDDEN = 0.94f;

    private final Tween opacity = new Tween(0f);
    /** 离原位多远:1 = 收着的位置与大小,0 = 原位原大。 */
    private final Tween away = new Tween(1f);

    /** 此刻该不该在。 */
    public void to(Frame f, boolean shown) {
        opacity.to(shown ? 1f : 0f, f.ms(Ease.T2), f.now());
        away.to(shown ? 0f : 1f, f.ms(Ease.T3), f.now(), Tween.Curve.SPRING);
    }

    /** 收完了:要它收,而且已经淡到看不见。 */
    public boolean gone(long nowMs) {
        return opacity.target() == 0f && !opacity.running(nowMs);
    }

    /**
     * @param pivotX,pivotY 小件底边的中点
     */
    public void push(Frame f, float pivotX, float pivotY) {
        IDrawSurface s = f.surface();
        float k = away.at(f.now());
        s.pushAlpha(opacity.at(f.now()));
        s.pushPose();
        if (k != 0f) {
            s.translate(pivotX, pivotY + RISE * k);
            s.scale(1f - (1f - SCALE_HIDDEN) * k);
            s.translate(-pivotX, -pivotY);
        }
    }

    public void pop(Frame f) {
        f.surface().popPose();
        f.surface().popAlpha();
    }
}
