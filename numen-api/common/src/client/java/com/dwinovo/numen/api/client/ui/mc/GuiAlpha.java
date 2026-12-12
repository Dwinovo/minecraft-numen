package com.dwinovo.numen.api.client.ui.mc;

/**
 * 界面此刻整体的不透明度:淡入淡出的卡、菜单、通知一类整块出现和消失的东西,画之前设一个值,画完设回 1。
 *
 * <p>1.21.6 起 {@code GuiGraphicsExtractor} 不再有全局着色({@code setColor} 与 {@code RenderSystem.getShaderColor} 一并没了),
 * 画的东西攒成渲染状态、帧末统一画。这个值由 {@code MixinGuiGraphics} 在填充、文字、贴图提交的那一刻乘进颜色的透明度,
 * 语义与旧代的着色器颜色一致:设了之后画的每一样都跟着淡。只在客户端渲染线程上用。
 */
public final class GuiAlpha {

    private static float alpha = 1f;
    /** 颜色三个分量一起乘的系数:反色混合画的东西(准星)靠它在"底"与"反色"之间过渡,透明度对它没有作用。 */
    private static float dim = 1f;

    private GuiAlpha() {}

    public static void set(float value) {
        alpha = value;
    }

    public static void setDim(float value) {
        dim = value;
    }

    public static float get() {
        return alpha;
    }

    /** 把 {@code argb} 的透明度乘上此刻的整体透明度,三个颜色分量乘上此刻的颜色系数。 */
    public static int apply(int argb) {
        if (alpha >= 1f && dim >= 1f) {
            return argb;
        }
        int a = Math.round((argb >>> 24) * Math.max(0f, alpha));
        int r = Math.round(((argb >> 16) & 0xFF) * dim);
        int g = Math.round(((argb >> 8) & 0xFF) * dim);
        int b = Math.round((argb & 0xFF) * dim);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }
}
