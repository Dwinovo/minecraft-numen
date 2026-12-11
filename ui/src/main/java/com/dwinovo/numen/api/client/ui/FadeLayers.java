package com.dwinovo.numen.api.client.ui;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 一个位置上轮流出现的几层东西(原型的 {@code .tr-ic>*}、{@code .cbtn>*}、{@code .tr-sum>span}):不在场的都是不透明度 0、
 * 缩到一半(composer 的是 0.4)、往下偏 4;轮到谁谁就淡入(320 毫秒、sheet 曲线)、带着弹簧曲线放大回原大小(480 毫秒)、偏移回到 0(480 毫秒、sheet),
 * 退场的反着走同样的过渡。画由调用方按每层此刻的 {@link View} 来(图标按缩放画、字按偏移画)。时间由调用方注入;减少动效时直接到位。
 */
public final class FadeLayers {

    private final float hiddenScale;
    private final float hiddenDy;

    /** 一层此刻的样子:不透明度 0..1、缩放(弹簧曲线,会略过 1)、往下偏多少。 */
    public record View(String name, float opacity, float scale, float dy) {}

    private final class Layer {
        final Tween opacity = new Tween(0f);
        final Tween scale = new Tween(hiddenScale);
        final Tween dy = new Tween(hiddenDy);
    }

    private final Map<String, Layer> layers = new LinkedHashMap<>();

    /** 图标那一类:不在场时缩到一半、往下偏 4(收起行的说明用偏移,图标用缩放)。 */
    public FadeLayers() {
        this(0.5f, 4f);
    }

    /** {@code hiddenScale}:不在场时缩到多少;{@code hiddenDy}:不在场时往下偏多少。 */
    public FadeLayers(float hiddenScale, float hiddenDy) {
        this.hiddenScale = hiddenScale;
        this.hiddenDy = hiddenDy;
    }

    /** 推进到 {@code nowMs},返回此刻看得见的各层(不透明度几乎为 0 的不返回)。第一次出现的那层直接在场,不从无到有。 */
    public List<View> update(String active, long nowMs, boolean reduced) {
        if (active != null && !layers.containsKey(active)) {
            Layer l = new Layer();
            if (layers.isEmpty()) {
                l.opacity.snap(1f);
                l.scale.snap(1f);
                l.dy.snap(0f);
            }
            layers.put(active, l);
        }
        List<View> out = new ArrayList<>(2);
        for (Map.Entry<String, Layer> e : layers.entrySet()) {
            boolean on = e.getKey().equals(active);
            Layer l = e.getValue();
            l.opacity.to(on ? 1f : 0f, reduced ? 0 : Ease.T2, nowMs);
            l.scale.to(on ? 1f : hiddenScale, reduced ? 0 : Ease.T3, nowMs, Tween.Curve.SPRING);
            l.dy.to(on ? 0f : hiddenDy, reduced ? 0 : Ease.T3, nowMs);
            float a = l.opacity.at(nowMs);
            if (a > 0.01f) out.add(new View(e.getKey(), a, Math.max(0.05f, l.scale.at(nowMs)), l.dy.at(nowMs)));
        }
        return out;
    }
}
