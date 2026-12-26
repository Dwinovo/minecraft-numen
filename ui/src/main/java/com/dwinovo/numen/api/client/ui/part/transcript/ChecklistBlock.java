package com.dwinovo.numen.api.client.ui.part.transcript;

import com.dwinovo.numen.api.client.ui.Ease;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.frame.Frame;
import com.dwinovo.numen.api.client.ui.part.transcript.Transcript.Check;
import com.dwinovo.numen.api.client.ui.richtext.Doc;
import com.dwinovo.numen.api.client.ui.richtext.RichLayout;
import com.dwinovo.numen.api.client.ui.richtext.RichText;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 她的一份计划,画成她说的一条清单消息:她的气泡,抬头一行强调色,下面一项一行(长的折行),每项第一行前面一个方格。
 * 做完的与划掉的字淡下去、加删除线;刚打上勾的方格先从中间往外填满,满了才出勾。
 */
final class ChecklistBlock {

    /** 打勾的过渡:方格从中间往外填满,满了再出勾。 */
    private static final int TICK_MS = 220;
    private static final int BOX = 7;
    private static final int BOX_COL = BOX + 4;

    static final class Box extends Placed {
        Transcript.Checklist c;
        final List<RichLayout.Laid> rows = new ArrayList<>();
        int maxLineW;
        int bodyH;

        @Override
        Transcript.Block block() {
            return c;
        }

        @Override
        Transcript.Speaker speaker() {
            return c.speaker();
        }

        @Override
        int entry() {
            return c.entry();
        }
    }

    /** 清单里每项第一次被看见打上勾的时刻;0 = 打开时就已经勾上,不播过渡。勾被取消就删掉,再勾上重新播。 */
    private final Map<String, Long> ticked = new HashMap<>();

    void reset() {
        ticked.clear();
    }

    Box place(TextCache text, IDrawSurface s, Transcript.Checklist c, Lane lane) {
        Box p = new Box();
        p.c = c;
        p.maxLineW = s.textWidth(c.header());
        int lines = 1;
        for (Transcript.CheckItem it : c.items()) {
            RichLayout.Laid row = text.wrap(s, it.text(), struck(it) ? Doc.STRIKE : 0, lane.bubbleInnerW() - BOX_COL);
            p.rows.add(row);
            p.maxLineW = Math.max(p.maxLineW, BOX_COL + row.width());
            lines += row.rows().size();
        }
        p.bodyH = lines * Lane.LINE_H + (BubbleBlock.PAD_TOP + BubbleBlock.PAD_BOTTOM);
        return p;
    }

    /** 冷块轻量测高:不写入 TextCache。 */
    static int measureBodyH(TextCache text, IDrawSurface s, Transcript.Checklist c, Lane lane) {
        int innerW = lane.bubbleInnerW() - BOX_COL;
        int lines = 1;
        for (Transcript.CheckItem it : c.items()) {
            RichLayout.Laid row = text.measureWrap(s, it.text(), struck(it) ? Doc.STRIKE : 0, innerW);
            lines += row.rows().size();
        }
        return lines * Lane.LINE_H + (BubbleBlock.PAD_TOP + BubbleBlock.PAD_BOTTOM);
    }

    static boolean struck(Transcript.CheckItem it) {
        return it.state() == Check.DONE || it.state() == Check.CANCELLED;
    }

    /** 这一项的勾记在哪个键下:哪一份清单、第几项、内容。 */
    private static String tickKey(Transcript.Checklist c, int i) {
        return c.key() + "#" + i + "#" + c.items().get(i).text();
    }

    /** 按这一帧的清单记下每项什么时候打上的勾;{@code opening} 时已经勾上的算历史,不播。 */
    void settle(Transcript.Checklist c, boolean opening, long now) {
        settle(c, opening, now, null);
    }

    void settle(Transcript.Checklist c, boolean opening, long now, java.util.Set<String> liveTickKeys) {
        for (int i = 0; i < c.items().size(); i++) {
            String key = tickKey(c, i);
            if (liveTickKeys != null) liveTickKeys.add(key);
            if (c.items().get(i).state() == Check.DONE) {
                ticked.computeIfAbsent(key, k -> opening ? 0L : now);
            } else {
                ticked.remove(key);
            }
        }
    }

    void retainKeys(java.util.Set<String> liveTickKeys) {
        ticked.keySet().retainAll(liveTickKeys);
    }

    int tickedSize() {
        return ticked.size();
    }

    void draw(Frame f, Box p, Lane lane, int y) {
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        int top = y + p.labelH();
        int bx = lane.left();
        lane.head(f, p, y);
        BubbleBlock.face(f, false, p.runEnd, bx, top, p.maxLineW + Lane.PAD_H * 2, p.bodyH, pal.s2());
        int tx = bx + Lane.PAD_H;
        int ty = top + BubbleBlock.PAD_TOP + BubbleBlock.TEXT_DY;
        s.drawText(p.c.header(), tx, ty, pal.accent(), false);
        ty += Lane.LINE_H;
        for (int i = 0; i < p.rows.size(); i++) {
            Transcript.CheckItem it = p.c.items().get(i);
            box(f, it.state(), ticked.getOrDefault(tickKey(p.c, i), 0L), tx, ty);
            RichLayout.Laid row = p.rows.get(i);
            RichText.paint(s, row, tx + BOX_COL, ty, Lane.LINE_H, struck(it) ? pal.text3() : pal.text(), pal.accent());
            ty += row.rows().size() * Lane.LINE_H;
        }
    }

    /**
     * 一项前面的方格:没做空心,正在做的边框呼吸,做完实心成功色、里面一枚白勾;划掉的空心,字已经划了线。
     */
    private static void box(Frame f, Check state, long tickedAt, int x, int y) {
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        long now = f.now();
        switch (state) {
            case DONE -> {
                float e = tickedAt == 0L ? 1f : Ease.sheet(Math.min(1f, (now - tickedAt) / (float) TICK_MS));
                if (e < 1f) {
                    int size = 1 + 2 * Math.round((BOX - 1) / 2f * e);   // 奇数边长,始终居中
                    int in = (BOX - size) / 2;
                    outline(s, x, y, pal.ok());
                    s.fillRect(x + in, y + in, size, size, pal.ok());
                    return;
                }
                s.fillRect(x, y, BOX, BOX, pal.ok());
                // 像素勾:短边两格往右下,长边三格往右上
                int[][] tick = {{1, 3}, {2, 4}, {3, 3}, {4, 2}, {5, 1}};
                for (int[] p : tick) s.fillRect(x + p[0], y + p[1], 1, 1, PanelPalette.ON_ACCENT);
            }
            case IN_PROGRESS -> {
                int a = 0x90 + (int) (0x6F * (0.5 + 0.5 * Math.sin(now / 250.0)));
                outline(s, x, y, (pal.waiting() & 0xFFFFFF) | (a << 24));
            }
            case PENDING, CANCELLED -> outline(s, x, y, pal.text3());
        }
    }

    private static void outline(IDrawSurface s, int x, int y, int argb) {
        s.fillRect(x, y, BOX, 1, argb);
        s.fillRect(x, y + BOX - 1, BOX, 1, argb);
        s.fillRect(x, y, 1, BOX, argb);
        s.fillRect(x + BOX - 1, y, 1, BOX, argb);
    }
}
