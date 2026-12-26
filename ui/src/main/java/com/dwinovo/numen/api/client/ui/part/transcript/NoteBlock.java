package com.dwinovo.numen.api.client.ui.part.transcript;

import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.NumenStyle;
import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.frame.Frame;
import com.dwinovo.numen.api.client.ui.richtext.RichLayout;
import com.dwinovo.numen.api.client.ui.richtext.RichText;

/**
 * 对话流里不是谁说的话的两种块:居中的一句提示(换了人设、整理过记忆、定时到点),和一条出了错的消息(照原型的错误卡:
 * 淡红底、红叉、一段话,右边一枚"设置"小按钮)。它们把连发断开。
 */
final class NoteBlock {

    private NoteBlock() {}

    private static final int NOTICE_PAD_H = 5, NOTICE_PAD_V = 2;
    /** 错误卡:上下内距 6、左右 7,叉与字之间 6;小按钮高 16、左右各 7。 */
    private static final int ERR_PAD_V = 6, ERR_PAD_H = 7, ERR_GAP = 6, ERR_BTN_H = 16, ERR_BTN_PAD = 7, ERR_ICON = 10;

    static final class Box extends Placed {
        Transcript.Block block;
        RichLayout.Laid lines;

        @Override
        Transcript.Block block() {
            return block;
        }
    }

    static Box place(TextCache text, IDrawSurface s, Transcript.Notice n, Lane lane) {
        Box p = new Box();
        p.block = n;
        p.lines = text.wrap(s, n.text(), 0, lane.bubbleMaxW() - NOTICE_PAD_H * 2);
        p.height = p.lines.rows().size() * Lane.LINE_H + NOTICE_PAD_V * 2;
        return p;
    }

    /** @param button 错误卡上那枚小按钮的字 */
    static Box place(TextCache text, IDrawSurface s, Transcript.Failure e, Lane lane, String button) {
        Box p = new Box();
        p.block = e;
        p.lines = text.wrap(s, e.text(), 0, lane.cardW() - ERR_PAD_H * 2 - ERR_ICON - ERR_GAP * 2 - buttonW(s, button));
        p.height = ERR_PAD_V * 2 + Math.max(p.lines.rows().size() * Lane.LINE_H, ERR_BTN_H);
        return p;
    }

    /** 冷块轻量测高:不写入 TextCache。 */
    static int measureH(TextCache text, IDrawSurface s, Transcript.Notice n, Lane lane) {
        RichLayout.Laid lines = text.measureWrap(s, n.text(), 0, lane.bubbleMaxW() - NOTICE_PAD_H * 2);
        return lines.rows().size() * Lane.LINE_H + NOTICE_PAD_V * 2;
    }

    /** 冷块轻量测高:不写入 TextCache。 */
    static int measureH(TextCache text, IDrawSurface s, Transcript.Failure e, Lane lane, String button) {
        RichLayout.Laid lines = text.measureWrap(s, e.text(), 0,
                lane.cardW() - ERR_PAD_H * 2 - ERR_ICON - ERR_GAP * 2 - buttonW(s, button));
        return ERR_PAD_V * 2 + Math.max(lines.rows().size() * Lane.LINE_H, ERR_BTN_H);
    }

    private static int buttonW(IDrawSurface s, String button) {
        return s.textWidth(button) + ERR_BTN_PAD * 2;
    }

    /** 提示行:几行各自居中。 */
    static void notice(Frame f, Box p, Lane lane, int y) {
        int ty = y + NOTICE_PAD_V + 1;
        for (RichLayout.Row row : p.lines.rows()) {
            RichText.paintRow(f.surface(), row, lane.mid() - row.end() / 2, ty, f.pal().text3(), f.pal().accent());
            ty += Lane.LINE_H;
        }
    }

    /**
     * 错误卡。
     *
     * @param key      这是第几块:小按钮的悬停按它记
     * @param settings 点了小按钮
     */
    static void failure(Frame f, Box p, Lane lane, int y, String button, String key, Runnable settings) {
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        int left = lane.left();
        int cw = lane.cardW();
        int lines = p.lines.rows().size();
        s.roundRect(left, y, cw, p.height, 5f, PanelPalette.fade(pal.err(), 0.12f), 0, 0f);
        int mid = y + p.height / 2;
        s.drawIcon("x", left + ERR_PAD_H, mid - ERR_ICON / 2f, ERR_ICON, pal.err());
        RichText.paint(s, p.lines, left + ERR_PAD_H + ERR_ICON + ERR_GAP, mid - lines * Lane.LINE_H / 2 + 1, Lane.LINE_H, pal.text(),
                pal.accent());
        int bw = buttonW(s, button);
        int bx = left + cw - ERR_PAD_H - bw;
        int by = mid - ERR_BTN_H / 2;
        float hv = f.hover("failure:" + key, f.over(bx, by, bw, ERR_BTN_H));
        s.roundRect(bx, by, bw, ERR_BTN_H, 3f, NumenStyle.mixColor(pal.s2(), pal.s3(), hv), 0, 0f);
        s.drawText(button, bx + ERR_BTN_PAD, NumenStyle.textTop(by, ERR_BTN_H), pal.text(), false);
        f.hit(bx, by, bw, ERR_BTN_H, settings);
    }
}
