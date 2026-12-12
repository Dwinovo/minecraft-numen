package com.dwinovo.numen.api.client.ui;

/**
 * 面板在 Numen 自己的虚拟尺寸里的摆法:屏幕按 {@link UiScale} 缩放后的可用大小里,面板居中,
 * 宽不超过 {@value #MAX_W}、高不超过 {@value #MAX_H},四周留 {@value #MARGIN_X} 与 {@value #MARGIN_Y} 的边。
 * 缩放先让着窗口({@link UiScale#within}):整块面板放得下才用放大的那一档;让到底还放不下,面板才变小。
 *
 * @param scale    每个虚拟单位占多少物理像素({@link UiScale#within})
 * @param virtualW 虚拟宽(物理宽 ÷ scale,向下取整)
 * @param virtualH 虚拟高
 */
public record PanelFrame(float scale, int virtualW, int virtualH, int x, int y, int w, int h) {

    public static final int MAX_W = 426;
    public static final int MAX_H = 280;
    public static final int MARGIN_X = 16;
    public static final int MARGIN_Y = 38;

    /**
     * @param windowW   窗口的物理像素宽
     * @param windowH   窗口的物理像素高
     * @param gameScale 游戏的界面尺寸
     */
    public static PanelFrame of(int windowW, int windowH, float gameScale) {
        float fit = Math.min(windowW / (float) (MAX_W + MARGIN_X), windowH / (float) (MAX_H + MARGIN_Y));
        float scale = UiScale.within(gameScale, fit);
        int vw = (int) Math.floor(windowW / scale);
        int vh = (int) Math.floor(windowH / scale);
        int w = Math.min(vw - MARGIN_X, MAX_W);
        int h = Math.min(vh - MARGIN_Y, MAX_H);
        return new PanelFrame(scale, vw, vh, (vw - w) / 2, (vh - h) / 2, w, h);
    }
}
