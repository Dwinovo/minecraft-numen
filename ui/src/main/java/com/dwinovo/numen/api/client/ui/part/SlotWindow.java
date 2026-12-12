package com.dwinovo.numen.api.client.ui.part;

import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.NumenStyle;
import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.TextClip;
import com.dwinovo.numen.api.client.ui.frame.Frame;

import java.util.List;

/**
 * 一扇摆着格子的窗,照原型的 {@code #bag}:一块面板色的面,顶上一行标题——一张脸、名字、一句说明、关闭钮——下面是一格一格的底,
 * 中间一道线和一行小标签把格子分成两半。
 *
 * <p>这里只画窗和每一格的底(指着的那格亮一档,空着的格可以垫一枚淡淡的图标,要紧的那格描一圈);格子里放什么、点了格子怎样,
 * 是摆这扇窗的那一边的事。版式也由那一边给:多宽多高、各行在哪、每格在哪。
 */
public final class SlotWindow {

    private SlotWindow() {}

    private static final int PAD_X = 8, HEAD_FACE = 12, HEAD_GAP = 5, CLOSE = 14, CLOSE_INSET = 5, LABEL_FACE = 8, LABEL_GAP = 4;
    private static final int GHOST = 12;

    /**
     * 一格。
     *
     * @param x      左缘(窗内)
     * @param y      上缘(窗内)
     * @param ghost  垫在底上的图标名:这一格空着、又只收某一类东西时给,告诉人它收什么;不垫是 {@code null}
     * @param marked 描一圈
     */
    public record Cell(int x, int y, String ghost, boolean marked) {}

    /**
     * 下半那几格上面的一行小标签。
     *
     * @param y 这一行的上缘(窗内)
     * @param h 这一行的高
     */
    public record Label(Avatar.Face face, String text, int y, int h) {}

    /**
     * @param key      这是谁的窗:各格的悬停过渡按它记
     * @param headY    标题那一行的上缘(窗内)
     * @param headH    标题那一行的高
     * @param caption  名字后面淡一些的那句说明
     * @param cell     一格的边长
     * @param ruleY    中间那道线的纵坐标(窗内)
     */
    public record Model(String key, int width, int height, int headY, int headH, Avatar.Face face, String name, String caption,
                        String closeTip, int cell, List<Cell> cells, int ruleY, Label label) {}

    /** 画在 {@code (x, y)} 起。 */
    public static void render(Frame f, Model m, int x, int y, Runnable close) {
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        float hp = f.hairline();
        s.roundRect(x, y, m.width(), m.height(), PageKit.PANEL_R, pal.panel(), PageKit.outline(pal), hp);

        // 标题:脸、名字、说明,右边是关闭钮
        int hy = y + m.headY();
        m.face().flat(s, x + PAD_X, NumenStyle.centerIn(hy, m.headH(), HEAD_FACE), HEAD_FACE);
        int cx = x + m.width() - CLOSE_INSET - CLOSE, cy = NumenStyle.centerIn(hy, m.headH(), CLOSE);
        int tx = x + PAD_X + HEAD_FACE + HEAD_GAP, room = cx - HEAD_GAP - tx;
        String name = "§l" + TextClip.fit(s, m.name(), room);
        int ty = NumenStyle.textTop(hy, m.headH());
        f.text(name, tx, ty, pal.text());
        int after = tx + s.textWidth(name) + HEAD_GAP;
        if (cx - HEAD_GAP - after > 0) f.text(TextClip.fit(s, m.caption(), cx - HEAD_GAP - after), after, ty, pal.text2());
        float ch = f.hover("slots:close:" + m.key(), f.over(cx, cy, CLOSE, CLOSE));
        s.roundRect(cx, cy, CLOSE, CLOSE, NumenStyle.R_BUTTON, PanelPalette.fade(pal.s1(), ch), 0, 0f);
        f.icon("x", cx + 2, cy + 2, CLOSE - 4, NumenStyle.mixColor(pal.text2(), pal.text(), ch), 0f);
        f.hit(cx, cy, CLOSE, CLOSE, close, m.closeTip());

        // 格子的底:比一格小半个单位的圆角块,指着的亮到第三档
        for (int i = 0; i < m.cells().size(); i++) {
            Cell c = m.cells().get(i);
            int gx = x + c.x(), gy = y + c.y();
            float hv = f.hover("slots:" + m.key() + ":" + i, f.over(gx, gy, m.cell(), m.cell()));
            s.roundRect(gx + 0.5f, gy + 0.5f, m.cell() - 1f, m.cell() - 1f, 2f, NumenStyle.mixColor(pal.s1(), pal.s3(), hv), 0, 0f);
            if (c.marked()) s.roundRect(gx, gy, m.cell(), m.cell(), 2.5f, 0, pal.text2(), 1f);
            if (c.ghost() != null) {
                f.icon(c.ghost(), gx + (m.cell() - GHOST) / 2f, gy + (m.cell() - GHOST) / 2f, GHOST, pal.text3(), 0f);
            }
        }

        s.roundRect(x, y + m.ruleY(), m.width(), hp, 0f, pal.hair(), 0, 0f);
        Label l = m.label();
        int ly = y + l.y();
        l.face().flat(s, x + PAD_X, NumenStyle.centerIn(ly, l.h(), LABEL_FACE), LABEL_FACE);
        f.text(TextClip.fit(s, l.text(), m.width() - PAD_X * 2 - LABEL_FACE - LABEL_GAP), x + PAD_X + LABEL_FACE + LABEL_GAP,
                NumenStyle.textTop(ly, l.h()), pal.text2());
    }
}
