package com.dwinovo.numen.api.client.ui.widget;

import com.dwinovo.numen.api.client.ui.IDrawSurface;

/**
 * 开合的箭头:朝右的 › 绕自己的中心转 {@code turn}×90°(顺时针到朝下),照原型里展开行的那枚
 * ({@code .li.open .cv} 转 90°)。{@link Disclosure} 与 {@link ExpandRow} 画的都是它。
 */
final class TurnArrow {

    /** 箭头那一格的边长。 */
    static final int SIZE = 10;

    private TurnArrow() {}

    /** 以 {@code (cx, cy)} 为中心画;{@code turn} 0 朝右,1 朝下。 */
    static void draw(IDrawSurface s, int cx, int cy, int color, float turn) {
        s.drawIcon("right", cx - SIZE / 2f, cy - SIZE / 2f, SIZE, color, 90f * turn);
    }
}
