package com.dwinovo.numen.api.client.ui;

/**
 * Numen 自己的界面缩放。游戏的"界面尺寸"只管原版的东西;Numen 的面板、快捷输入、按键说话条用自己的缩放:
 * 游戏 2 → 2.25,3 → 2.5,4 → 2.75(小于等于 2 时是游戏的一又八分之一倍,往上每档只长四分之一)。
 * 屏幕里按 {@code 我们的 / 游戏的} 再缩一次,布局用我们自己的虚拟尺寸。
 */
public final class UiScale {

    private UiScale() {}

    /** 游戏界面尺寸 {@code gameScale} 对应的 Numen 缩放:每个虚拟单位占多少物理像素。 */
    public static float ours(float gameScale) {
        return gameScale <= 2f ? gameScale * 1.125f : 2.25f + (gameScale - 2f) * 0.25f;
    }

    /** 屏幕里要在游戏的画布上再乘的系数:{@code 我们的 / 游戏的}。 */
    public static float factor(float gameScale) {
        return ours(gameScale) / gameScale;
    }
}
