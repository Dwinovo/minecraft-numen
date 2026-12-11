package com.dwinovo.numen.api.client.ui.part;

import com.dwinovo.numen.api.client.ui.Ease;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.NumenStyle;
import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.TextClip;
import com.dwinovo.numen.api.client.ui.Tween;
import com.dwinovo.numen.api.client.ui.frame.Frame;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 输入框<b>上方</b>的斜杠命令补全菜单:一列候选,选中的那行亮一层。只管画——收一份候选和一个选中下标,不认识命令是什么、也不管键盘。
 * 往上长是因为输入框在面板底部:往下没地方,而且往上正好压在对话流上,视线不用离开正在打的字。
 *
 * <p>进退场照原型的 {@code #quick}:不透明度走 T2,下面 6、缩到 .94 的位移与缩放走 T3 的弹簧,缩放原点在底边正中。
 * 收起后候选已经没了,淡出那几帧接着画收起前的那一屏。
 */
public final class CommandMenu {

    /** 行高 18、行内缩 4、圆角 3,外面一圈 3 的内边距;和资料面板里的模型列表同一套(原型的 .pmi)。 */
    private static final int ROW_H = 18;
    private static final int PAD = 3;
    private static final int ROW_PAD = 4;
    /** 带记号的行行首这个记号。 */
    private static final String MARK = "›";

    /**
     * 一行候选。
     *
     * @param note    靠右的说明;按不动时这里是理由
     * @param marked  行首带记号(这条命令会动她)
     */
    public record Row(String label, String note, boolean enabled, boolean marked) {}

    /** 每行的选中进度(按标签记),选中与否走 {@link Ease#T1};这一帧不在窗内的行从里面去掉。 */
    private final Map<String, Tween> marks = new HashMap<>();
    private final Tween shownA = new Tween(0f);
    private final Tween shownK = new Tween(0f);
    /** 退场时接着画的那一屏。 */
    private List<Row> rows = List.of();
    private int selected;

    /** 可见行数(候选多于这个数就滚动,让选中的那行始终在窗内)。 */
    public static int visibleRows(int total) {
        return Math.min(total, NumenStyle.POPUP_MAX_ROWS);
    }

    /** 菜单总高;没有候选返回 0。 */
    public static int height(int total) {
        int n = visibleRows(total);
        return n == 0 ? 0 : n * ROW_H + PAD * 2;
    }

    /**
     * 画在输入框上方。
     *
     * @param open   这一帧该不该在场
     * @param bottom 菜单的底边(贴着输入框的顶边)
     */
    public void render(Frame f, List<Row> candidates, int selectedIndex, boolean open, int x, int bottom, int w) {
        long now = f.now();
        shownA.to(open ? 1f : 0f, f.ms(Ease.T2), now);
        shownK.to(open ? 1f : 0f, f.ms(Ease.T3), now, Tween.Curve.SPRING);
        if (open) {
            rows = candidates;
            selected = selectedIndex;
        }
        float a = shownA.at(now);
        // 淡到 0.1 以下不画:四边形此前已被着色器丢掉,字不能多留几帧(不透明度 0..3 的字色原版当不透明画)
        if (a < 0.1f || rows.isEmpty()) return;
        float k = shownK.at(now);
        IDrawSurface s = f.surface();
        float cx = x + w / 2f, scale = 0.94f + 0.06f * k;
        s.pushPose();
        s.translate(0, 6 * (1f - k));
        s.translate(cx, bottom);
        s.scale(scale);
        s.translate(-cx, -bottom);
        s.pushAlpha(a);
        list(f, x, bottom, w);
        s.popAlpha();
        s.popPose();
    }

    /** 面上是不透明的面板色、半径 5、一圈 s2 的发丝线与一层淡影(原型里名字胶囊的那块面),选中行是一层 s1。 */
    private void list(Frame f, int x, int bottom, int w) {
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        int total = rows.size();
        int shown = visibleRows(total);
        int h = height(total);
        int y = bottom - h;
        s.roundRect(x - 1, y + 0.5f, w + 2, h + 2, 5.5f, 0x14000000, 0, 0f);
        s.roundRect(x, y, w, h, 5f, pal.solid(), pal.s2(), f.hairline());

        int first = windowStart(selected, total, shown);
        marks.keySet().retainAll(rows.subList(first, first + shown).stream().map(Row::label).toList());
        for (int i = 0; i < shown; i++) {
            Row row = rows.get(first + i);
            Tween mark = marks.computeIfAbsent(row.label(), key -> new Tween(0f));
            mark.to(first + i == selected ? 1f : 0f, f.ms(Ease.T1), f.now());
            row(s, pal, row, mark.at(f.now()), x + PAD, y + PAD + i * ROW_H, w - PAD * 2);
        }
    }

    /** 让选中行落在窗内的起始下标。 */
    private static int windowStart(int selected, int total, int shown) {
        if (total <= shown) return 0;
        int start = selected - shown / 2;
        return Math.max(0, Math.min(start, total - shown));
    }

    private static void row(IDrawSurface s, PanelPalette pal, Row row, float picked, int x, int y, int w) {
        if (picked > 0f) s.roundRect(x, y, w, ROW_H, 3f, PanelPalette.fade(pal.s1(), picked), 0, 0f);
        int textY = NumenStyle.textTop(y, ROW_H);
        int left = x + ROW_PAD;
        if (row.marked()) s.drawText(MARK, left, textY, row.enabled() ? pal.accent() : pal.text3(), false);
        left += s.textWidth(MARK) + 2;

        int labelColor = !row.enabled() ? pal.text3() : NumenStyle.mixColor(pal.text2(), pal.text(), picked);
        s.drawText(row.label(), left, textY, labelColor, false);

        // 说明靠右,剩多少画多少;按不动时这里是理由,所以宁可挤掉标签也要留给它
        if (row.note().isEmpty()) return;
        int labelEnd = left + s.textWidth(row.label()) + 6;
        int room = x + w - ROW_PAD - labelEnd;
        if (room <= 0) return;
        String clipped = TextClip.fit(s, row.note(), room);
        s.drawText(clipped, x + w - ROW_PAD - s.textWidth(clipped), textY, row.enabled() ? pal.text3() : pal.err(), false);
    }
}
