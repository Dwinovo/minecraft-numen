package com.dwinovo.numen.api.client.ui;

/**
 * Numen 自己的界面缩放。游戏的"界面尺寸"只管原版的东西;Numen 的面板用自己的缩放,比游戏的大一些:
 * 游戏 2 → 2.5,3 → 2.75,4 → 3(小于等于 2 时是游戏的一又四分之一倍,往上每档只长四分之一)。
 * 这是窗口够大时的样子;窗口放不下整块面板时让到放得下({@link #within}),先保住版面,再谈放大。
 * 屏幕里按 {@code 我们的 / 游戏的} 再缩一次,布局用我们自己的虚拟尺寸。
 */
public final class UiScale {

    /** 缩放的一档。 */
    public static final float STEP = 0.25f;

    private UiScale() {}

    /** 窗口够大时,游戏界面尺寸 {@code gameScale} 对应的 Numen 缩放:每个虚拟单位占多少物理像素。 */
    public static float ours(float gameScale) {
        return gameScale <= 2f ? gameScale * 1.25f : 2.5f + (gameScale - 2f) * STEP;
    }

    /**
     * 这个窗口里用的缩放。{@code fit} 是整块面板刚好放得下时的缩放:{@link #ours} 不超过它就用 {@link #ours};超过了就一档一档
     * 让下来,最低让到游戏自己的界面尺寸——再小,点阵字(中文一个点对不上一个像素)就缺笔画了,宁可面板小一点。
     * {@link #ours} 本来就不比游戏的大时(界面尺寸 4 以上)不让。
     */
    public static float within(float gameScale, float fit) {
        float wanted = ours(gameScale);
        float lowest = Math.min(gameScale, wanted);
        float stepped = (float) Math.floor(fit / STEP) * STEP;
        return Math.max(lowest, Math.min(wanted, stepped));
    }
}
