package com.dwinovo.numen.api.client.ui.part.transcript;

import com.dwinovo.numen.api.client.ui.NumenStyle;
import com.dwinovo.numen.api.client.ui.TextWrap;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.TextClip;
import com.dwinovo.numen.api.client.ui.frame.Frame;
import com.dwinovo.numen.api.client.ui.richtext.Doc;
import com.dwinovo.numen.api.client.ui.richtext.RichLayout;
import com.dwinovo.numen.api.client.ui.richtext.RichText;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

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
    /** 气泡里的缩略图:边长、间距、与正文之间留的空。 */
    static final int PIC = 48, PIC_GAP = 3, PIC_TOP = 3;
    /** 格子里写的字,相邻两行的 y 差。 */
    private static final int LABEL_PITCH = 9;

    static final class Box extends Placed {
        Transcript.Bubble b;
        RichLayout.Laid text;
        int maxLineW;
        /** 这一帧画出来的缩略图格子(绝对坐标),由屏幕层按编号贴纹理。 */
        final List<Transcript.PictureSlot> pictureSlots = new ArrayList<>();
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
        return place(text, s, b, lane, null);
    }

    static Box place(TextCache text, IDrawSurface s, Transcript.Bubble b, Lane lane,
                     Map<Doc, RichLayout.Laid> frameLaid) {
        Box p = new Box();
        p.b = b;
        int innerW = lane.bubbleInnerW();
        RichLayout.Laid pre = frameLaid == null ? null : frameLaid.get(b.body());
        if (pre != null) {
            text.putLaid(b.body(), innerW, pre);
            p.text = pre;
        } else {
            p.text = text.lay(s, b.body(), innerW);
        }
        p.maxLineW = maxLineW(s, b, p.text.width(), innerW);
        return p;
    }

    private static int maxLineW(IDrawSurface s, Transcript.Bubble b, int textW, int innerW) {
        int maxLineW = textW;
        if (b.quote() != null) {
            maxLineW = Math.max(maxLineW, Math.min(innerW,
                    QUOTE_IN + Math.max(s.textWidth(b.quote().who()), s.textWidth(b.quote().snippet()))));
        }
        if (!b.pictures().isEmpty()) {
            maxLineW = Math.max(maxLineW, picWidth(b.pictures().size(), innerW));
        }
        return maxLineW;
    }

    /** 根据已测出的正文行数与最宽行宽计算气泡面高(与 {@link #bodyH(Box)} 共用同一套公式)。 */
    static int bodyH(IDrawSurface s, Transcript.Bubble b, int textRows, int textW, int innerW) {
        int quoteH = b.quote() != null ? QUOTE_H : 0;
        int maxLineW = maxLineW(s, b, textW, innerW);
        return quoteH + textRows * Lane.LINE_H + picsH(b.pictures().size(), maxLineW) + (PAD_TOP + PAD_BOTTOM);
    }

    /** 冷块轻量测高:不写入 TextCache。 */
    static int measureBodyH(TextCache text, IDrawSurface s, Transcript.Bubble b, Lane lane) {
        int innerW = lane.bubbleInnerW();
        RichLayout.Laid laid = text.measureLay(s, b.body(), innerW);
        return bodyH(s, b, laid.rows().size(), laid.width(), innerW);
    }

    /** 气泡的面多高(不含上面的名字)。 */
    static int bodyH(Box p) {
        return p.quoteH() + p.text.rows().size() * Lane.LINE_H + picsH(p.b.pictures().size(), p.maxLineW)
                + (PAD_TOP + PAD_BOTTOM);
    }

    private static int picColumns(int width) {
        return Math.max(1, (width + PIC_GAP) / (PIC + PIC_GAP));
    }

    private static int picWidth(int count, int width) {
        int cols = Math.min(count, picColumns(width));
        return cols * PIC + (cols - 1) * PIC_GAP;
    }

    /** 缩略图那几行占多高(含与正文之间留的空);没有图是 0。 */
    private static int picsH(int n, int maxLineW) {
        if (n == 0) return 0;
        int cols = picColumns(maxLineW);
        int rows = (n + cols - 1) / cols;
        return PIC_TOP + rows * PIC + (rows - 1) * PIC_GAP;
    }

    static void draw(Frame f, Box p, Lane lane, int y, Transcript.ClearedPictures cleared) {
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
        p.pictureSlots.clear();
        if (!b.pictures().isEmpty()) {
            // 缩略图排在正文下面,按气泡内宽换行;格子位置留给屏幕层贴纹理
            int top = p.textTop() + p.text.rows().size() * Lane.LINE_H + PIC_TOP;
            int cols = picColumns(p.maxLineW);
            int left = p.x + Lane.PAD_H;
            int empty = PanelPalette.fade(b.own() ? PanelPalette.ON_ACCENT : pal.text3(), 0.25f);
            for (int i = 0; i < b.pictures().size(); i++) {
                int px = left + (i % cols) * (PIC + PIC_GAP);
                int py = top + (i / cols) * (PIC + PIC_GAP);
                s.roundRect(px, py, PIC, PIC, 3f, empty, 0, f.hairline());
                String id = b.pictures().get(i);
                p.pictureSlots.add(new Transcript.PictureSlot(id, px, py, PIC));
                if (cleared.gone().test(id)) {
                    clearedLabel(s, cleared.label(), px, py, b.own() ? PanelPalette.ON_ACCENT : pal.text3());
                }
            }
        }
    }

    /** 取不到的图:格子里居中写一句话,放不下一行的匀开折行。 */
    private static void clearedLabel(IDrawSurface s, String label, int x, int y, int ink) {
        List<String> lines = TextWrap.balanced(label, PIC - 6, s::textWidth, 3);
        int top = NumenStyle.textTop(y, PIC, lines.size(), LABEL_PITCH);
        for (int i = 0; i < lines.size(); i++) {
            s.drawText(lines.get(i), x + (PIC - s.textWidth(lines.get(i))) / 2, top + i * LABEL_PITCH, ink, false);
        }
    }

    /** 气泡的面:没有底的描一圈;连发最后一块带尾角——靠发话那侧的下角半径 2,其余 5。清单消息用的是同一块面。 */
    static void face(Frame f, boolean own, boolean runEnd, int x, int y, int w, int h, int fill) {
        float tail = runEnd ? TAIL : RADIUS;
        f.surface().roundRect(x, y, w, h, RADIUS, RADIUS, own ? tail : RADIUS, own ? RADIUS : tail, fill,
                fill == 0 ? f.pal().s3() : 0, f.hairline() * 1.5f);
    }
}
