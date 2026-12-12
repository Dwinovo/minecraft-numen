package com.dwinovo.numen.api.client.ui.part.transcript;

import com.dwinovo.numen.api.client.ui.NumenStyle;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.TextClip;
import com.dwinovo.numen.api.client.ui.frame.Frame;
import com.dwinovo.numen.api.client.ui.richtext.RichLayout;
import com.dwinovo.numen.api.client.ui.richtext.RichText;

/**
 * 一句话的气泡,照原型的 {@code .bub}:圆角 5 的一块面,里面是折好的正文;主人自己的贴右缘、强调色底,她的在左边、一层淡底,
 * 她另一位主人的只描一圈。连发最后一块靠发话那侧的下角是尾角(半径 2)。回复别人的话时顶上多一条引用条。
 */
final class BubbleBlock {

    private BubbleBlock() {}

    private static final float RADIUS = 5f, TAIL = 2f;
    static final int PAD_TOP = 4, PAD_BOTTOM = 5;
    /**
     * 字在自己那一行里往下让多少:一行 11 高、字 8 高,上下各该空 1.5,落到整数格上取 2。这样一行的气泡(高 20)里
     * 字的上下各空 6,竖直方向正好居中;清单消息的字同一个数。
     */
    static final int TEXT_DY = 2;
    /** 气泡顶上的引用条:两行(谁、那句),左缘一道竖线;{@code QUOTE_IN} 是字离竖线多远。 */
    static final int QUOTE_H = 20;
    private static final int QUOTE_IN = 6;

    static final class Box extends Placed {
        Transcript.Bubble b;
        RichLayout.Laid text;
        int maxLineW;
        /** 画出来的面在哪(这一帧画过才有):点中、搜索描边、跳到引的那句时闪一下都按它。 */
        int x, y, w, h;

        @Override
        Transcript.Block block() {
            return b;
        }

        @Override
        Transcript.Speaker speaker() {
            return b.speaker();
        }

        @Override
        int entry() {
            return b.entry();
        }

        int quoteH() {
            return b.quote() != null ? QUOTE_H : 0;
        }

        /** 正文第一行的顶边(点链接按它换算是第几行)。 */
        int textTop() {
            return y + PAD_TOP + TEXT_DY + quoteH();
        }
    }

    static Box place(TextCache text, IDrawSurface s, Transcript.Bubble b, Lane lane) {
        Box p = new Box();
        p.b = b;
        int innerW = lane.bubbleInnerW();
        p.text = text.lay(s, b.body(), innerW);
        p.maxLineW = p.text.width();
        if (b.quote() != null) {
            p.maxLineW = Math.max(p.maxLineW, Math.min(innerW,
                    QUOTE_IN + Math.max(s.textWidth(b.quote().who()), s.textWidth(b.quote().snippet()))));
        }
        return p;
    }

    /** 气泡的面多高(不含上面的名字)。 */
    static int bodyH(Box p) {
        return p.quoteH() + p.text.rows().size() * Lane.LINE_H + (PAD_TOP + PAD_BOTTOM);
    }

    static void draw(Frame f, Box p, Lane lane, int y) {
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        Transcript.Bubble b = p.b;
        p.w = p.maxLineW + Lane.PAD_H * 2;
        p.h = bodyH(p);
        p.y = y + p.labelH();
        // 主人自己的贴右缘;别人的在脸那一列右边
        p.x = b.own() ? lane.right() - p.w : lane.left();
        if (!b.own()) lane.head(f, p, y);
        int fill = switch (b.fill()) {
            case HERS -> pal.s2();
            case OWN -> pal.accent();
            case QUEUED -> PanelPalette.fade(pal.accent(), 0.5f);
            case OUTLINE -> 0;
        };
        face(f, b.own(), p.runEnd, p.x, p.y, p.w, p.h, fill);
        if (b.quote() != null) {
            // 引用条:一道强调色竖线、谁(强调色)、那句(淡字)
            int qx = p.x + Lane.PAD_H, qy = p.y + PAD_TOP;
            int ink = b.own() ? PanelPalette.ON_ACCENT : pal.accent();
            int dim = b.own() ? PanelPalette.ON_ACCENT : pal.text3();
            s.fillRect(qx, qy, 2, QUOTE_H - 3, ink);
            int room = p.w - Lane.PAD_H * 2 - QUOTE_IN;
            int ty = NumenStyle.textTop(qy, QUOTE_H - 3, 2, 9);   // 两行字与左边那道竖线一样高
            s.drawText(TextClip.fit(s, b.quote().who(), room), qx + QUOTE_IN, ty, ink, false);
            s.drawText(TextClip.fit(s, b.quote().snippet(), room), qx + QUOTE_IN, ty + 9, dim, false);
        }
        int ink = switch (b.ink()) {
            case TEXT -> pal.text();
            case FAINT -> pal.text3();
            case ON_ACCENT -> PanelPalette.ON_ACCENT;
        };
        RichText.paint(s, p.text, p.x + Lane.PAD_H, p.textTop(), Lane.LINE_H, ink, pal.accent());
    }

    /** 气泡的面:没有底的描一圈;连发最后一块带尾角——靠发话那侧的下角半径 2,其余 5。清单消息用的是同一块面。 */
    static void face(Frame f, boolean own, boolean runEnd, int x, int y, int w, int h, int fill) {
        float tail = runEnd ? TAIL : RADIUS;
        f.surface().roundRect(x, y, w, h, RADIUS, RADIUS, own ? tail : RADIUS, own ? RADIUS : tail, fill,
                fill == 0 ? f.pal().s3() : 0, f.hairline() * 1.5f);
    }
}
