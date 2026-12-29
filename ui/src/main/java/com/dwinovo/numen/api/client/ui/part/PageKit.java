package com.dwinovo.numen.api.client.ui.part;

import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.NumenStyle;
import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.RowPlace;
import com.dwinovo.numen.api.client.ui.TextClip;
import com.dwinovo.numen.api.client.ui.frame.Frame;
import com.dwinovo.numen.api.client.ui.widget.Segmented;
import com.dwinovo.numen.api.client.ui.widget.Toggle;

/**
 * 整页(设置、召唤)共用的零件,照原型的 {@code .phead}、{@code .grp}、{@code .li}:页头是一个 18 的返回钮加"上一页 › 这一页"的面包屑,
 * 正文是一块块发丝描边的组,组里一行行(图标格、标题加小字说明、右边的值或箭头,或者一个单选点),行之间一道发丝线。
 * 每一行都说自己在组里的位置({@link RowPlace}),底与线照它画在组框里面。
 * 每样都画在给它的位置上,能点的地方登记在 {@link Frame} 里,悬停的底色走它的过渡(T1)。
 */
public final class PageKit {

    private PageKit() {}

    public static final int HEAD_H = 28;
    /** 面板与整页的圆角半径,照原型(它的 {@code #panel} 最后生效的是 6)。 */
    public static final float PANEL_R = 6f;
    /** 一行不带说明的高,与带说明的高(原型 .li 的 min-height 24;带 .ds 的上下各 4、两行字)。 */
    public static final int ROW_H = 24;
    public static final int ROW_DS_H = 30;
    /** 组里的行左右各缩进多少。 */
    public static final int ROW_PAD_X = 7;
    /** 小标题的字离它那一条的顶多远:标题挨着下面那一组,上边留得多。右边要对着它摆东西(一个数)的也用这个。 */
    public static final int GROUP_TITLE_TOP = 10;
    /** 小标题占的高:上边 {@link #GROUP_TITLE_TOP}、字、下边 3。 */
    public static final int GROUP_TITLE_H = GROUP_TITLE_TOP + NumenStyle.TEXT_INK + 3;
    /** 没有小标题的两组之间(原型 .grp 的 margin-top)。 */
    public static final int GROUP_GAP = 6;
    /** 图标钮(原型的 .sbtn)的边长。 */
    public static final int ICON_BUTTON = 18;
    private static final int LINE_H = 11;
    private static final int SQ = 13;

    /**
     * 一页的底:整块矩形铺满面板的实色。屏幕先给面板铺一层,盖上来的整页(设置、召唤)再各铺一层盖住下面那页。
     * 面板的圆角与整体的不透明度不在这里:屏幕把整块面板画在一个面板层上,贴回去时裁圆角、乘不透明度。
     */
    public static void pageBody(IDrawSurface s, PanelPalette pal, int x, int y, int w, int h) {
        s.roundRect(x, y, w, h, 0f, pal.solid(), 0, 0f);
    }

    /** 一块面板色的面(面板、浮在世界上的小件)最外面那圈发丝线的颜色:与叠加层同一种墨色(夜间白、日间黑)的 8%。 */
    public static int outline(PanelPalette pal) {
        return PanelPalette.fade(pal.hair() | 0xFF000000, 0.08f);
    }

    /** 面板最外面一圈淡的发丝线,压在所有页上面。 */
    public static void panelOutline(IDrawSurface s, PanelPalette pal, int x, int y, int w, int h) {
        s.roundRect(x, y, w, h, PANEL_R, 0, outline(pal), s.hairline());
    }

    /** 整块面板的不透明度:调色板里面板底那一档的不透明度。 */
    public static float panelOpacity(PanelPalette pal) {
        return (pal.panel() >>> 24) / 255f;
    }

    // ---- 页头 ----

    /**
     * 页头:返回钮(18 的格,发丝描边)、上一页(淡)、箭头、这一页(粗)。底下一道发丝线。点返回钮或上一页都是 {@code back}。
     * 返回页头占的高。
     */
    public static int phead(Frame f, int x, int y, int w, String parent, String title, Runnable back) {
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        float hp = f.hairline();
        int bx = x + 6, by = y + (HEAD_H - 18) / 2;
        float h = f.hover("back", f.over(bx, by, 18, 18));
        s.roundRect(bx, by, 18, 18, 3f, PanelPalette.fade(pal.s1(), h), PanelPalette.fade(pal.s3(), 1f), hp);
        f.icon("left", bx + 4, by + 4, 10, NumenStyle.mixColor(pal.text2(), pal.text(), h), 0f);
        f.hit(bx, by, 18, 18, back);
        int tx = bx + 18 + 6, ty = NumenStyle.textTop(y, HEAD_H);
        int pw = s.textWidth(parent);
        float ph = f.hover("crumb", f.over(tx, y, pw + 4, HEAD_H));
        f.text(parent, tx, ty, NumenStyle.mixColor(pal.text3(), pal.text(), ph));
        f.hit(tx, y, pw + 4, HEAD_H, back);
        tx += pw + 3;
        f.icon("right", tx, y + (HEAD_H - 8) / 2, 8, pal.text3(), 0f);
        tx += 8 + 3;
        f.text("§l" + TextClip.fit(s, title, x + w - 8 - tx), tx, ty, pal.text());
        s.roundRect(x, y + HEAD_H - hp, w, hp, 0f, pal.hair(), 0, 0f);
        return HEAD_H;
    }

    /**
     * 只有标题的页头(窗口里的分区页:左边那一列已经说了这是哪儿,不要返回钮与上一页):一行粗体的标题,底下一道发丝线。
     * 右边留给窗口自己的图标钮。返回页头占的高。
     */
    public static int title(Frame f, int x, int y, int w, String title) {
        IDrawSurface s = f.surface();
        f.text("§l" + TextClip.fit(s, title, w - 10 - 48), x + 10, NumenStyle.textTop(y, HEAD_H), f.pal().text());
        s.roundRect(x, y + HEAD_H - f.hairline(), w, f.hairline(), 0f, f.pal().hair(), 0, 0f);
        return HEAD_H;
    }

    // ---- 组 ----

    /** 小标题(原型 .gt):粗体、正文色。返回它占的高({@link #GROUP_TITLE_H})。 */
    public static int groupTitle(Frame f, int x, int y, String t) {
        f.text("§l" + t, x + 1, y + GROUP_TITLE_TOP, f.pal().text());
        return GROUP_TITLE_H;
    }

    /** 一组的外框(样子见 {@link NumenStyle#group})。行都画在它里面,不压着它。 */
    public static void groupFrame(Frame f, int x, int y, int w, int h) {
        NumenStyle.group(f.surface(), x, y, w, h, f.pal().s3());
    }

    /** 组里一行的底与顶上那道线(见 {@link NumenStyle#groupRow});{@code hover} 是底色的进度,没有悬停的行给 0。 */
    private static void ground(Frame f, int x, int y, int w, int h, RowPlace place, float hover) {
        NumenStyle.groupRow(f.surface(), x, y, w, h, place, PanelPalette.fade(f.pal().s1(), hover), f.pal().s3());
    }

    /**
     * 一行导航:可选的图标格(13、半径 4、发丝描边、次级色的图标)、标题、可选的小字说明(淡)、右边的值(次级)或箭头。
     * {@code place} 是它在组里的位置。返回这一行的高。
     */
    public static int navRow(Frame f, String key, int x, int y, int w, String icon, String label, String ds, String value,
                             boolean chevron, RowPlace place, Runnable run) {
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        int h = ds == null ? ROW_H : ROW_DS_H;
        float hv = f.hover(key, f.over(x, y, w, h) && run != null);
        ground(f, x, y, w, h, place, hv);
        int ix = x + ROW_PAD_X;
        if (icon != null) {
            int sy = y + (h - SQ) / 2;
            s.roundRect(ix, sy, SQ, SQ, 4f, 0, pal.s3(), f.hairline());
            f.icon(icon, ix + 2, sy + 2, 9, pal.text2(), 0f);
            ix += SQ + 6;
        }
        int right = x + w - ROW_PAD_X;
        if (chevron) {
            right -= 10;
            f.icon("right", right, y + (h - 10) / 2, 10, pal.text3(), 0f);
            right -= 6;
        }
        if (value != null && !value.isEmpty()) {
            // 名字用不着的地方都给值;两边都长时各占一半
            int named = Math.max(s.textWidth(label), ds == null ? 0 : s.textWidth(ds));
            String v = TextClip.fit(s, value, Math.max((right - ix) / 2, right - ix - named - 6));
            right -= s.textWidth(v);
            f.text(v, right, NumenStyle.textTop(y, h), pal.text2());
            right -= 6;
        }
        int room = Math.max(8, right - ix);
        int ly = NumenStyle.textTop(y, h, ds == null ? 1 : 2, LINE_H);
        f.text(TextClip.fit(s, label, room), ix, ly, pal.text());
        if (ds != null) f.text(TextClip.fit(s, ds, room), ix, ly + LINE_H, pal.text3());
        f.hit(x, y, w, h, run);
        return h;
    }

    /** 一行动作(复制、打开文件夹、删除):只有名字,字色 {@code ink} 由调用方给,整行可点。{@code place} 是它在组里的位置。返回这一行的高。 */
    public static int actionRow(Frame f, String key, int x, int y, int w, String label, int ink, RowPlace place, Runnable run) {
        ground(f, x, y, w, ROW_H, place, f.hover(key, f.over(x, y, w, ROW_H)));
        f.text(TextClip.fit(f.surface(), label, w - 2 * ROW_PAD_X), x + ROW_PAD_X, NumenStyle.textTop(y, ROW_H), ink);
        f.hit(x, y, w, ROW_H, run);
        return ROW_H;
    }

    /**
     * 一行的左半:名字与可选的小字说明;右边留出 {@code tailW} 给调用方放东西(值、输入框、滑条、图标钮)。
     * 这一行自己不接点击、没有悬停。{@code label} 是 {@code null} 时只画行顶那道线(这一行里只放调用方自己的东西,例如一枚钮)。
     * {@code place} 是它在组里的位置。返回这一行的高。
     */
    public static int row(Frame f, int x, int y, int w, String label, String ds, int tailW, RowPlace place) {
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        int h = ds == null ? ROW_H : ROW_DS_H;
        ground(f, x, y, w, h, place, 0f);
        if (label == null) return h;
        int lx = x + ROW_PAD_X, room = Math.max(8, x + w - ROW_PAD_X - tailW - (tailW > 0 ? 6 : 0) - lx);
        int ly = NumenStyle.textTop(y, h, ds == null ? 1 : 2, LINE_H);
        f.text(TextClip.fit(s, label, room), lx, ly, pal.text());
        if (ds != null) f.text(TextClip.fit(s, ds, room), lx, ly + LINE_H, pal.text3());
        return h;
    }

    /** 图标钮(原型的 .sbtn):{@link #ICON_BUTTON} 见方的格,指着时一层 s1、图标亮一档;{@code tip} 是指着它时说的话(没有是 {@code null})。 */
    public static void iconButton(Frame f, String key, int x, int y, String icon, String tip, Runnable run) {
        PanelPalette pal = f.pal();
        float hv = f.hover(key, f.over(x, y, ICON_BUTTON, ICON_BUTTON));
        f.surface().roundRect(x, y, ICON_BUTTON, ICON_BUTTON, NumenStyle.R_BUTTON, PanelPalette.fade(pal.s1(), hv), 0, 0f);
        f.icon(icon, x + 4, y + 4, 10, NumenStyle.mixColor(pal.text2(), pal.text(), hv), 0f);
        f.hit(x, y, ICON_BUTTON, ICON_BUTTON, run, tip);
    }

    /**
     * 一行开合(原型 .li 带 .coll 的那一行):名字在左,行尾的箭头随 {@code open}(0 收着到 1 开着)转 90°;整行可点。
     * {@code place} 是它在组里的位置。返回这一行的高。
     */
    public static int foldRow(Frame f, String key, int x, int y, int w, String label, float open, RowPlace place, Runnable run) {
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        float hv = f.hover(key, f.over(x, y, w, ROW_H));
        ground(f, x, y, w, ROW_H, place, hv);
        int right = x + w - ROW_PAD_X - 10;
        f.icon("right", right, y + (ROW_H - 10) / 2, 10, pal.text3(), 90f * open);
        f.text(TextClip.fit(s, label, Math.max(8, right - 6 - (x + ROW_PAD_X))), x + ROW_PAD_X, NumenStyle.textTop(y, ROW_H), pal.text());
        f.hit(x, y, w, ROW_H, run);
        return ROW_H;
    }

    /** 一行单选:前面一个 9 的圈,选中时圈与里面的点都是正文色、整行淡底。返回高。 */
    public static int radioRow(Frame f, String key, int x, int y, int w, String label, String ds, boolean on, RowPlace place,
                               Runnable run) {
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        int h = ds == null ? ROW_H : ROW_DS_H;
        float hv = f.hover(key, f.over(x, y, w, h));
        float sel = f.hover(key + ":on", on);
        ground(f, x, y, w, h, place, Math.max(hv, sel));
        int rx = x + ROW_PAD_X, ry = ds == null ? y + (h - 9) / 2 : y + 5;
        s.roundRect(rx, ry, 9, 9, 4.5f, 0, NumenStyle.mixColor(pal.text3(), pal.text(), sel), f.hairline());
        if (sel > 0.02f) {
            float d = 4f * sel;
            s.roundRect(rx + 4.5f - d / 2f, ry + 4.5f - d / 2f, d, d, d / 2f, PanelPalette.fade(pal.text(), sel), 0, 0f);
        }
        int tx = rx + 9 + 6, room = Math.max(8, x + w - ROW_PAD_X - tx);
        int ly = NumenStyle.textTop(y, h, ds == null ? 1 : 2, LINE_H);
        f.text(TextClip.fit(s, label, room), tx, ly, pal.text());
        if (ds != null) f.text(TextClip.fit(s, ds, room), tx, ly + LINE_H, pal.text3());
        f.hit(x, y, w, h, run);
        return h;
    }

    /**
     * 一行开关:名字(可选的小字说明)在左,行尾一个开关(原型的 .tog);{@code lead} 是名字左边留给调用方画东西的宽(一张脸),
     * 不留是 0。整行可点;{@code tip} 是指着这一行时说的话(没有是 {@code null})。{@code place} 是它在组里的位置。返回这一行的高。
     */
    public static int toggleRow(Frame f, String key, int x, int y, int w, int lead, String label, String ds, boolean on,
                                RowPlace place, String tip, Runnable run) {
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        int h = ds == null ? ROW_H : ROW_DS_H;
        float hv = f.hover(key, f.over(x, y, w, h));
        ground(f, x, y, w, h, place, hv);
        float knob = f.anim(key + ":knob", on ? 1f : 0f, com.dwinovo.numen.api.client.ui.Ease.T1, com.dwinovo.numen.api.client.ui.Tween.Curve.SHEET);
        int tx = x + w - ROW_PAD_X - Toggle.W;
        Toggle.paint(s, pal.s3(), pal.text(), pal.solid(), tx, y + (h - Toggle.H) / 2, knob, true);
        int lx = x + ROW_PAD_X + (lead > 0 ? lead + 6 : 0), room = Math.max(8, tx - 6 - lx);
        int ly = NumenStyle.textTop(y, h, ds == null ? 1 : 2, LINE_H);
        f.text(TextClip.fit(s, label, room), lx, ly, pal.text());
        if (ds != null) f.text(TextClip.fit(s, ds, room), lx, ly + LINE_H, pal.text3());
        f.hit(x, y, w, h, run, tip);
        return h;
    }

    /**
     * 一行几选一:名字在左,行尾一个分段钮(样子见 {@link Segmented#paint})。{@code tones} 是每格选中时的状态色(中性的给 {@code null})。
     * {@code pick} 是 {@code null} 时这一行置灰、点不动,指着它说 {@code lockedTip}(没有是 {@code null})。
     * {@code place} 是它在组里的位置。返回这一行的高。
     */
    public static int segmentRow(Frame f, String key, int x, int y, int w, String label, java.util.List<String> options,
                                 int[] tones, int current, RowPlace place, String lockedTip, java.util.function.IntConsumer pick) {
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        int h = ROW_H;
        ground(f, x, y, w, h, place, 0f);
        int sw = Segmented.widthFor(options, s::textWidth);
        int sx = x + w - ROW_PAD_X - sw, sy = y + (h - Segmented.H) / 2;
        float knob = f.anim(key + ":knob", current, com.dwinovo.numen.api.client.ui.Ease.T2, com.dwinovo.numen.api.client.ui.Tween.Curve.SHEET);
        boolean live = pick != null;
        int hovered = live && f.over(sx, sy, sw, Segmented.H) ? Segmented.cellAt(sx, sw, options.size(), f.mouseX()) : -1;
        // 置灰:选中那格的字退到次级色,其余不变
        Segmented.Inks inks = new Segmented.Inks(pal.s3(), pal.s2(), pal.text3(), live ? pal.text() : pal.text2(), pal.text2(), pal.text3());
        Segmented.paint(s, inks, tones, options, sx, sy, sw, Segmented.H, knob, hovered);
        f.text(TextClip.fit(s, label, Math.max(8, sx - 6 - (x + ROW_PAD_X))), x + ROW_PAD_X, NumenStyle.textTop(y, h),
                live ? pal.text() : pal.text2());
        if (live) {
            for (int i = 0; i < options.size(); i++) {
                int cell = i;
                int left = Segmented.cellLeft(sx, sw, options.size(), i);
                f.hit(left, sy, Segmented.cellLeft(sx, sw, options.size(), i + 1) - left, Segmented.H, () -> pick.accept(cell));
            }
        } else if (lockedTip != null) {
            f.tip(x, y, w, h, lockedTip);
        }
        return h;
    }

    /** 一段折行的字(说明、组下面的灰字):每行 11 高。返回它占的高。 */
    public static int paragraph(Frame f, int x, int y, int w, String text, int argb) {
        java.util.List<String> lines = com.dwinovo.numen.api.client.ui.TextWrap.wrap(text, w, f.surface()::textWidth, 0);
        for (int i = 0; i < lines.size(); i++) {
            f.text(lines.get(i), x, NumenStyle.textTop(y + i * LINE_H, LINE_H), argb);
        }
        return lines.size() * LINE_H;
    }

    /** 行里的小钮(原型的 .btn.sm.gh):没有底,指着时一层 s1。{@code right} 是它的右缘;返回它的宽。 */
    public static int smallButton(Frame f, String key, int right, int y, int rowH, String label, Runnable run) {
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        int bw = s.textWidth(label) + 14, bh = 16, bx = right - bw, by = y + (rowH - bh) / 2;
        float hv = f.hover(key, f.over(bx, by, bw, bh));
        s.roundRect(bx, by, bw, bh, NumenStyle.R_BUTTON, PanelPalette.fade(pal.s1(), hv), 0, 0f);
        f.text(label, bx + 7, NumenStyle.textTop(by, bh), NumenStyle.mixColor(pal.text2(), pal.text(), hv));
        f.hit(bx, by, bw, bh, run);
        return bw;
    }

    // ---- 钮 ----

    /** 主按钮(强调色底、白字、半径 4);悬停向白色走 15%。 */
    public static void primary(Frame f, String key, int x, int y, int w, int h, String label, boolean enabled, Runnable run) {
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        float hv = f.hover(key, enabled && f.over(x, y, w, h));
        int base = enabled ? pal.accent() : PanelPalette.fade(pal.accent(), 0.4f);
        s.roundRect(x, y, w, h, 4f, NumenStyle.mixColor(base, 0xFFFFFFFF, 0.15f * hv), 0, 0f);
        int tw = s.textWidth(label);
        f.text(label, x + (w - tw) / 2, NumenStyle.textTop(y, h), PanelPalette.ON_ACCENT);
        if (enabled) f.hit(x, y, w, h, run);
    }

    /**
     * 普通按钮(原型的 .btn:一层 s2,指着时深到 s3,正文色的字,半径 4);与主按钮成对用。
     * {@code icon} 不是 {@code null} 时字前面一枚图标,图标与字一起居中。
     */
    public static void button(Frame f, String key, int x, int y, int w, int h, String icon, String label, Runnable run) {
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        float hv = f.hover(key, f.over(x, y, w, h));
        s.roundRect(x, y, w, h, 4f, NumenStyle.mixColor(pal.s2(), pal.s3(), hv), 0, 0f);
        int lead = icon == null ? 0 : BUTTON_ICON + 4;
        int tx = x + (w - lead - s.textWidth(label)) / 2;
        if (icon != null) f.icon(icon, tx, y + (h - BUTTON_ICON) / 2f, BUTTON_ICON, pal.text2(), 0f);
        f.text(label, tx + lead, NumenStyle.textTop(y, h), pal.text());
        f.hit(x, y, w, h, run);
    }

    /** 这样一枚普通按钮要多宽:字、可选的图标,两边各 7。 */
    public static int buttonWidth(Frame f, String icon, String label) {
        return f.surface().textWidth(label) + 14 + (icon == null ? 0 : BUTTON_ICON + 4);
    }

    private static final int BUTTON_ICON = 9;

    /** 输入框的框(原型 .summon .field),样子见 {@link NumenStyle#fieldFrame};聚焦与否走过渡。 */
    public static void fieldBox(Frame f, String key, int x, int y, int w, int h, boolean focused) {
        PanelPalette pal = f.pal();
        NumenStyle.fieldFrame(f.surface(), x, y, w, h, pal.s3(), pal.text3(), pal.text(), f.hover(key + ":focus", focused));
    }
}
