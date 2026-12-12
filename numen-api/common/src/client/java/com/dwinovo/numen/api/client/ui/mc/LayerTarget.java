package com.dwinovo.numen.api.client.ui.mc;

import com.mojang.blaze3d.pipeline.RenderTarget;

/**
 * 嵌套的 {@code GuiRenderer} 此刻该画进哪张画布:{@link Layer} 在画离屏画布的那一趟里设下它,画完清掉;平时是 null,
 * 游戏的渲染器画主画布。{@code MixinGuiRenderer} 在渲染器取画布的那一处读它。只在客户端渲染线程上用。
 */
public final class LayerTarget {

    private static RenderTarget current;

    private LayerTarget() {}

    public static void set(RenderTarget target) {
        current = target;
    }

    public static RenderTarget current() {
        return current;
    }
}
