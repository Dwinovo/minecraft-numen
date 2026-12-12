package com.dwinovo.numen.api.client.ui.mc;

/**
 * 一整块东西一起淡入淡出(原型里整个元素的 {@code opacity}):调用方 {@link #push} 一个系数,之后画的字、四边形、图标、头
 * 的不透明度都乘上它,画完 {@link #pop} 还回去。嵌套时系数相乘。字走颜色里的 alpha、四边形走整体着色,所以不依赖
 * {@code GuiGraphicsExtractor.setColor}(它对攒着还没冲的字不起作用)。
 */
public final class UiAlpha {

    private static float current = 1f;

    private UiAlpha() {}

    /** 乘上 {@code factor};返回之前的值,给 {@link #pop}。 */
    public static float push(float factor) {
        float before = current;
        current = before * Math.max(0f, Math.min(1f, factor));
        return before;
    }

    public static void pop(float before) {
        current = before;
    }

    public static float get() {
        return current;
    }

    /**
     * 这个颜色的字画不画:原版把 alpha 0 到 3 的字色当不透明画,淡出到最后那几帧字会突然变实;所以淡到这么淡就不画。
     */
    public static boolean textVisible(int argb) {
        return (argb >>> 24) >= 4;
    }

    /** 把当前系数乘进一个 ARGB 颜色的 alpha。 */
    public static int apply(int argb) {
        if (current >= 0.999f) return argb;
        int a = Math.round((argb >>> 24) * current);
        return (argb & 0xFFFFFF) | (a << 24);
    }
}
