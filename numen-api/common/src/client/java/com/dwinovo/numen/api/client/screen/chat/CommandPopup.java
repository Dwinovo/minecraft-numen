package com.dwinovo.numen.api.client.screen.chat;

import com.dwinovo.numen.api.client.command.Completion;
import com.dwinovo.numen.api.client.data.ClientPrefs;
import com.dwinovo.numen.api.client.ui.Ease;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.NumenStyle;
import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.Tween;

import java.util.List;
import java.util.Map;

/**
 * 输入框<b>上方</b>的斜杠命令补全弹层。
 *
 * <p>纯绘制:收一份候选和一个选中下标就画,不认识命令是什么、也不管键盘。往上长是因为
 * 输入框在面板底部——往下没地方,而且往上正好压在对话流上,视线不用离开正在打的字。
 */
final class CommandPopup {

    /** 行高 18、行内缩 4、圆角 3,外面一圈 3 的内边距;和资料面板里的模型列表同一套(原型的 .pmi)。 */
    private static final int ROW_H = 18;
    private static final int PAD = 3;
    private static final int ROW_PAD = 4;
    /** 会动她的命令,行首这个记号。纯提示,见 {@code ChatCommand#touchesContext}。 */
    private static final String MARK = "›";

    private CommandPopup() {}

    /** 可见行数(候选多于这个数就滚动,让选中的那行始终在窗内)。 */
    static int visibleRows(int total) {
        return Math.min(total, NumenStyle.POPUP_MAX_ROWS);
    }

    /** 弹层总高;没有候选返回 0。 */
    static int height(int total) {
        int rows = visibleRows(total);
        return rows == 0 ? 0 : rows * ROW_H + PAD * 2;
    }

    /**
     * 画在输入框上方:面上是不透明的面板色、半径 5、一圈 s2 的发丝线与一层淡影(原型里名字胶囊的那块面),选中行是一层 s1(原型列表行的悬停)。
     *
     * @param bottom 输入框的顶边——弹层的底边贴着它
     * @param marks  每行的选中进度(按标签记),选中与否走 {@link Ease#T1};这一帧不在窗内的行从里面去掉
     */
    static void render(IDrawSurface s, List<Completion> rows, int selected, int x, int bottom, int w,
                       Map<String, Tween> marks, long now) {
        int total = rows.size();
        int shown = visibleRows(total);
        if (shown == 0) {
            return;
        }
        PanelPalette pal = PanelPalette.of(com.dwinovo.numen.api.client.screen.UiTheme.current().isDark(),
                PanelPalette.DEFAULT_ACCENT);
        float hp = 1f / com.dwinovo.numen.api.client.ui.mc.VectorTextures.unit();
        int h = height(total);
        int y = bottom - h;
        s.roundRect(x - 1, y + 0.5f, w + 2, h + 2, 5.5f, 0x14000000, 0, 0f);
        s.roundRect(x, y, w, h, 5f, pal.solid(), pal.s2(), hp);

        int first = windowStart(selected, total, shown);
        marks.keySet().retainAll(rows.subList(first, first + shown).stream().map(Completion::label).toList());
        for (int i = 0; i < shown; i++) {
            Completion row = rows.get(first + i);
            Tween mark = marks.computeIfAbsent(row.label(), k -> new Tween(0f));
            mark.to(first + i == selected ? 1f : 0f, ClientPrefs.motion(Ease.T1), now);
            drawRow(s, pal, row, mark.at(now), x + PAD, y + PAD + i * ROW_H, w - PAD * 2);
        }
    }

    /** 让选中行落在窗内的起始下标。 */
    private static int windowStart(int selected, int total, int shown) {
        if (total <= shown) {
            return 0;
        }
        int start = selected - shown / 2;
        return Math.max(0, Math.min(start, total - shown));
    }

    private static void drawRow(IDrawSurface s, PanelPalette pal, Completion row, float picked, int x, int y, int w) {
        if (picked > 0f) {
            s.roundRect(x, y, w, ROW_H, 3f, PanelPalette.fade(pal.s1(), picked), 0, 0f);
        }
        int textY = y + (ROW_H - 8) / 2 + 1;
        int left = x + ROW_PAD;
        if (row.touchesContext()) {
            s.drawText(MARK, left, textY, row.enabled() ? pal.accent() : pal.text3(), false);
        }
        left += s.textWidth(MARK) + 2;

        int labelColor = !row.enabled() ? pal.text3() : NumenStyle.mixColor(pal.text2(), pal.text(), picked);
        s.drawText(row.label(), left, textY, labelColor, false);

        // 说明靠右,剩多少画多少;不可用时这里是理由,所以宁可挤掉 label 也要留给它。
        String note = row.note();
        if (note.isEmpty()) {
            return;
        }
        int labelEnd = left + s.textWidth(row.label()) + 6;
        int room = x + w - ROW_PAD - labelEnd;
        if (room <= 0) {
            return;
        }
        String clipped = com.dwinovo.numen.api.client.ui.TextClip.fit(s, note, room);
        s.drawText(clipped, x + w - ROW_PAD - s.textWidth(clipped), textY, row.enabled() ? pal.text3() : pal.err(), false);
    }
}
