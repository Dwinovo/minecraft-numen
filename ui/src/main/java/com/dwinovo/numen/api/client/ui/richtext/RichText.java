package com.dwinovo.numen.api.client.ui.richtext;

import com.dwinovo.numen.api.client.ui.IDrawSurface;

/**
 * 富文本落到画布上的那一处:样式(粗、斜、删除线、链接的下划线)翻成画布认的写法,量宽与落笔都从这里走,
 * 所以"量出来多宽"与"画出来多宽"是同一回事。颜色由调用方给:正文一种、链接与 @ 到的名字一种。
 */
public final class RichText {

    private RichText() {}

    /** 画布认的样式记号:粗 {@code §l}、斜 {@code §o}、删除线 {@code §m}、下划线 {@code §n}。 */
    private static String marks(int style, boolean underline) {
        if ((style & (Doc.BOLD | Doc.ITALIC | Doc.STRIKE)) == 0 && !underline) return "";
        StringBuilder sb = new StringBuilder(8);
        if ((style & Doc.BOLD) != 0) sb.append("§l");
        if ((style & Doc.ITALIC) != 0) sb.append("§o");
        if ((style & Doc.STRIKE) != 0) sb.append("§m");
        if (underline) sb.append("§n");
        return sb.toString();
    }

    /** 这张画布上的量法:一段字在某种样式下多宽(粗体更宽,斜体、删除线不变)。 */
    public static RichLayout.Metrics metrics(IDrawSurface s) {
        return (text, style) -> s.textWidth(marks(style, false) + text);
    }

    /** 一段字在某种样式下多宽。 */
    public static int width(IDrawSurface s, String text, int style) {
        return s.textWidth(marks(style, false) + text);
    }

    /**
     * 把排好的整份画在 {@code (x, y)} 起,每行 {@code rowH} 高:链接与 @ 到的名字用 {@code accent}(链接再加下划线),
     * 其余用 {@code ink};代码铺一层字色的淡底。
     */
    public static void paint(IDrawSurface s, RichLayout.Laid laid, int x, int y, int rowH, int ink, int accent) {
        laid.paint(new RichLayout.Canvas() {
            @Override
            public void backdrop(int bx, int by, int w, int h) {
                s.fillRect(bx, by, w, h, (ink & 0xFFFFFF) | 0x26000000);
            }

            @Override
            public void text(RichLayout.Frag f, int fx, int fy) {
                frag(s, f, fx, fy, ink, accent);
            }
        }, x, y, rowH);
    }

    /** 只画一行(行首在 {@code x}):每行要各自居中的地方用。 */
    public static void paintRow(IDrawSurface s, RichLayout.Row row, int x, int y, int ink, int accent) {
        for (RichLayout.Frag f : row.frags()) frag(s, f, x + f.x(), y, ink, accent);
    }

    private static void frag(IDrawSurface s, RichLayout.Frag f, int x, int y, int ink, int accent) {
        boolean accented = f.link() != null || (f.style() & Doc.ACCENT) != 0;
        s.drawText(marks(f.style(), f.link() != null) + f.text(), x, y, accented ? accent : ink, false);
    }
}
