package com.dwinovo.numen.api.client.ui.part;

import com.dwinovo.numen.api.client.ui.Ease;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.Tween;
import com.dwinovo.numen.api.client.ui.frame.Frame;

/**
 * 浮在世界上的小件(快捷输入、按住说话)出现的那一下,照原型的 {@code #quick,#ptt}:从看不见、往下偏 6、缩到 0.94 的地方淡入,
 * 带着弹簧回到原位原大。缩放的轴是小件底边的中点。收起没有过渡:不再画它就是没了,主人眼前立刻干净。
 *
 * <p>小件照自己平时的坐标画,夹在 {@link #push} 与 {@link #pop} 之间。一个对象是一次出现,从第一次 {@link #push} 起算。
 */
public final class Reveal {

    private static final float RISE = 6f;
    private static final float SCALE_HIDDEN = 0.94f;

    private final Tween opacity = new Tween(0f);
    /** 离原位多远:1 = 出现之前的位置与大小,0 = 原位原大。 */
    private final Tween away = new Tween(1f);

    /**
     * @param pivotX,pivotY 小件底边的中点
     */
    public void push(Frame f, float pivotX, float pivotY) {
        IDrawSurface s = f.surface();
        long now = f.now();
        opacity.to(1f, f.ms(Ease.T2), now);
        away.to(0f, f.ms(Ease.T3), now, Tween.Curve.SPRING);
        float k = away.at(now);
        s.pushAlpha(opacity.at(now));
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
