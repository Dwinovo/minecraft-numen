package com.dwinovo.numen.api.client.ui.part;

import com.dwinovo.numen.api.client.ui.NumenStyle;
import com.dwinovo.numen.api.client.ui.frame.Frame;

/**
 * 一页里竖着滚的一块:页在 {@link #begin} 与 {@link #end} 之间照常从上往下画,这里管裁到视口、接滚轮、记滚到哪、
 * 内容比视口高时在右缘画一根滚动条。内容有多高由页画完告诉它({@link #end}),所以不用页先量一遍。
 */
public final class Scroller {

    /** 滚轮一格滚多少。 */
    private static final int STEP = 24;

    private double offset;
    /** 最多能滚多少(上一帧量出来的)。 */
    private int max;
    private int viewX, viewY, viewW, viewH;

    /**
     * 开始画这一块:之后画的都裁在视口里。返回内容的顶边——视口的顶边减去已经滚过的,页从它开始往下排。
     */
    public int begin(Frame f, int x, int y, int w, int h) {
        viewX = x;
        viewY = y;
        viewW = w;
        viewH = h;
        offset = Math.max(0, Math.min(offset, max));
        f.pushClip(x, y, w, h);
        f.wheel(x, y, w, h, amount -> offset = Math.max(0, Math.min(offset - amount * STEP, max)));
        return y - (int) offset;
    }

    /** 画完了:{@code bottom} 是内容画到的底边(和 {@link #begin} 返回的顶边同一套坐标)。 */
    public void end(Frame f, int bottom) {
        int contentH = bottom + (int) offset - viewY;
        max = Math.max(0, contentH - viewH);
        if (max > 0) {
            int thumbH = Math.max(10, viewH * viewH / contentH);
            int thumbY = viewY + (int) ((viewH - thumbH) * (offset / max));
            f.surface().roundRect(viewX + viewW - NumenStyle.SCROLLBAR_W - 1, thumbY, NumenStyle.SCROLLBAR_W, thumbH,
                    NumenStyle.SCROLLBAR_W / 2f, f.pal().s3(), 0, 0f);
        }
        f.popClip();
    }
}
