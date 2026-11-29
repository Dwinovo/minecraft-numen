package com.dwinovo.numen.api.client.screen;

import com.dwinovo.numen.api.client.data.ClientPrefs;
import com.dwinovo.numen.api.client.ui.Ease;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.NumenStyle;
import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.TextClip;
import com.dwinovo.numen.api.client.ui.Tween;
import com.dwinovo.numen.api.client.ui.mc.VectorTextures;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 整页(设置、召唤)共用的画法,照原型的 {@code .phead}、{@code .grp}、{@code .li}:页头是一个 18 的返回钮加"上一页 › 这一页"的面包屑,
 * 正文是一块块发丝描边的组,组里一行行(图标格、标题加小字说明、右边的值或箭头,或者一个单选点),行之间一道发丝线。
 * 每帧 {@link #begin} 清掉上一帧登记的可点处,画的同时登记;点击由 {@link #click} 按登记的找。悬停的底色走 {@link Tween}(T1)。
 */
public final class PageKit {

    public static final int HEAD_H = 28;
    /** 面板与整页的圆角半径,照原型(它的 {@code #panel} 最后生效的是 6)。 */
    public static final float PANEL_R = 6f;

    /**
     * 一页的底:整块矩形铺满面板的实色。屏幕先给面板铺一层,盖上来的整页(设置、召唤)再各铺一层盖住下面那页。
     * 面板的圆角与整体的不透明度不在这里:屏幕把整块面板画在一个面板层上,贴回去时裁圆角、乘不透明度(见 {@code Layer})。
     */
    public static void pageBody(IDrawSurface s, PanelPalette pal, int x, int y, int w, int h) {
        s.roundRect(x, y, w, h, 0f, pal.solid(), 0, 0f);
    }

    /** 面板最外面一圈淡的发丝线,压在所有页上面。 */
    public static void panelOutline(IDrawSurface s, int x, int y, int w, int h) {
        int line = PanelPalette.fade(UiTheme.current().isDark() ? 0xFFFFFFFF : 0xFF000000, 0.08f);
        s.roundRect(x, y, w, h, PANEL_R, 0, line, 1f / VectorTextures.unit());
    }

    /** 整块面板的不透明度:调色板里面板底那一档的不透明度。 */
    public static float panelOpacity(PanelPalette pal) {
        return (pal.panel() >>> 24) / 255f;
    }
    /** 一行不带说明的高,与带说明的高(原型 .li 的 min-height 24;带 .ds 的上下各 4、两行字)。 */
    public static final int ROW_H = 24;
    public static final int ROW_DS_H = 30;
    private static final int ROW_PAD_X = 7;
    private static final int LINE_H = 11;
    private static final int SQ = 13;

    private record Hit(int x, int y, int w, int h, Runnable run) {
        boolean has(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    private final List<Hit> hits = new ArrayList<>();
    private final Map<String, Tween> hovers = new HashMap<>();
    private IDrawSurface s;
    private PanelPalette pal;
    private int mx, my;
    private long now;
    /** 只在这个矩形里的点才算点中(正文被裁出视口时,露在外面的行不接点击);null = 不限。 */
    private int[] clip;

    /** 开一帧:清掉上一帧的可点处。 */
    public void begin(IDrawSurface surface, PanelPalette palette, int mouseX, int mouseY, long nowMs) {
        this.s = surface;
        this.pal = palette;
        this.mx = mouseX;
        this.my = mouseY;
        this.now = nowMs;
        hits.clear();
        clip = null;
    }

    public PanelPalette pal() {
        return pal;
    }

    public void clip(int x, int y, int w, int h) {
        clip = new int[] {x, y, w, h};
    }

    public void unclip() {
        clip = null;
    }

    /** 点在这一帧登记的某处上就执行它并返回 true。后登记的在上面。 */
    public boolean click(double x, double y) {
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (h.has(x, y)) {
                h.run.run();
                return true;
            }
        }
        return false;
    }

    private void hit(int x, int y, int w, int h, Runnable run) {
        if (run == null) return;
        if (clip != null) {
            int x0 = Math.max(x, clip[0]), y0 = Math.max(y, clip[1]);
            int x1 = Math.min(x + w, clip[0] + clip[2]), y1 = Math.min(y + h, clip[1] + clip[3]);
            if (x1 <= x0 || y1 <= y0) return;
            hits.add(new Hit(x0, y0, x1 - x0, y1 - y0, run));
            return;
        }
        hits.add(new Hit(x, y, w, h, run));
    }

    public boolean over(int x, int y, int w, int h) {
        if (mx < x || mx >= x + w || my < y || my >= y + h) return false;
        return clip == null || (mx >= clip[0] && mx < clip[0] + clip[2] && my >= clip[1] && my < clip[1] + clip[3]);
    }

    /** 悬停进度 0..1,按 key 各记各的。 */
    public float hover(String key, boolean on) {
        Tween t = hovers.computeIfAbsent(key, k -> new Tween(0f));
        t.to(on ? 1f : 0f, ClientPrefs.motion(Ease.T1), now);
        return t.at(now);
    }

    private float hairline() {
        return 1f / VectorTextures.unit();
    }

    public void text(String t, int x, int y, int argb) {
        if ((argb >>> 24) >= 8) s.drawText(t, x, y, argb, false);
    }

    public void icon(String name, int x, int y, int size, int argb) {
        if ((argb >>> 24) >= 4) s.drawIcon(name, x, y, size, argb, 0f);
    }

    // ---- 页头 ----

    /**
     * 页头:返回钮(18 的格,发丝描边)、上一页(淡)、箭头、这一页(粗)。底下一道发丝线。点返回钮或上一页都是 {@code back}。
     * 返回页头占的高。
     */
    public int phead(int x, int y, int w, String parent, String title, Runnable back) {
        float hp = hairline();
        int bx = x + 6, by = y + (HEAD_H - 18) / 2;
        float h = hover("back", over(bx, by, 18, 18));
        s.roundRect(bx, by, 18, 18, 3f, PanelPalette.fade(pal.s1(), h), PanelPalette.fade(pal.s3(), 1f), hp);
        icon("left", bx + 4, by + 4, 10, NumenStyle.mixColor(pal.text2(), pal.text(), h));
        hit(bx, by, 18, 18, back);
        int tx = bx + 18 + 6, ty = y + (HEAD_H - 8) / 2 + 1;
        int pw = s.textWidth(parent);
        float ph = hover("crumb", over(tx, y, pw + 4, HEAD_H));
        text(parent, tx, ty, NumenStyle.mixColor(pal.text3(), pal.text(), ph));
        hit(tx, y, pw + 4, HEAD_H, back);
        tx += pw + 3;
        icon("right", tx, y + (HEAD_H - 8) / 2, 8, pal.text3());
        tx += 8 + 3;
        text("§l" + TextClip.fit(s, title, x + w - 8 - tx), tx, ty, pal.text());
        s.roundRect(x, y + HEAD_H - hp, w, hp, 0f, pal.hair(), 0, 0f);
        return HEAD_H;
    }

    // ---- 组 ----

    /** 小标题(原型 .gt):粗体、正文色。返回它占的高(含上边的 10 与下边的 3)。 */
    public int groupTitle(int x, int y, String t) {
        text("§l" + t, x + 1, y + 10, pal.text());
        return 10 + 8 + 3;
    }

    /** 一组的外框:发丝描边、半径 4。画在行之后,盖在行的边上。 */
    public void groupFrame(int x, int y, int w, int h) {
        s.roundRect(x, y, w, h, 4f, 0, pal.s3(), hairline());
    }

    /**
     * 一行导航:可选的图标格(13、半径 4、发丝描边、次级色的图标)、标题、可选的小字说明(淡)、右边的值(次级)或箭头。
     * {@code first} 为假时顶上一道发丝线。返回这一行的高。
     */
    public int navRow(String key, int x, int y, int w, String icon, String label, String ds, String value, boolean chevron,
                      boolean first, Runnable run) {
        int h = ds == null ? ROW_H : ROW_DS_H;
        float hv = hover(key, over(x, y, w, h) && run != null);
        s.roundRect(x, y, w, h, 0f, PanelPalette.fade(pal.s1(), hv), 0, 0f);
        if (!first) s.roundRect(x, y, w, hairline(), 0f, pal.s3(), 0, 0f);
        int ix = x + ROW_PAD_X;
        if (icon != null) {
            int sy = y + (h - SQ) / 2;
            s.roundRect(ix, sy, SQ, SQ, 4f, 0, pal.s3(), hairline());
            icon(icon, ix + 2, sy + 2, 9, pal.text2());
            ix += SQ + 6;
        }
        int right = x + w - ROW_PAD_X;
        if (chevron) {
            right -= 10;
            icon("right", right, y + (h - 10) / 2, 10, pal.text3());
            right -= 6;
        }
        if (value != null && !value.isEmpty()) {
            String v = TextClip.fit(s, value, Math.max(20, (right - ix) / 2));
            right -= s.textWidth(v);
            text(v, right, y + (h - 8) / 2 + 1, pal.text2());
            right -= 6;
        }
        int room = Math.max(8, right - ix);
        int ly = ds == null ? y + (h - 8) / 2 + 1 : y + 4 + 1;
        text(TextClip.fit(s, label, room), ix, ly, pal.text());
        if (ds != null) text(TextClip.fit(s, ds, room), ix, ly + LINE_H, pal.text3());
        hit(x, y, w, h, run);
        return h;
    }

    /** 一行单选:前面一个 9 的圈,选中时圈与里面的点都是正文色、整行淡底。返回高。 */
    public int radioRow(String key, int x, int y, int w, String label, String ds, boolean on, boolean first, Runnable run) {
        int h = ds == null ? ROW_H : ROW_DS_H;
        float hv = hover(key, over(x, y, w, h));
        float sel = hover(key + ":on", on);
        s.roundRect(x, y, w, h, 0f, PanelPalette.fade(pal.s1(), Math.max(hv, sel)), 0, 0f);
        if (!first) s.roundRect(x, y, w, hairline(), 0f, pal.s3(), 0, 0f);
        int rx = x + ROW_PAD_X, ry = ds == null ? y + (h - 9) / 2 : y + 5;
        s.roundRect(rx, ry, 9, 9, 4.5f, 0, NumenStyle.mixColor(pal.text3(), pal.text(), sel), hairline());
        if (sel > 0.02f) {
            float d = 4f * sel;
            s.roundRect(rx + 4.5f - d / 2f, ry + 4.5f - d / 2f, d, d, d / 2f, PanelPalette.fade(pal.text(), sel), 0, 0f);
        }
        int tx = rx + 9 + 6, room = Math.max(8, x + w - ROW_PAD_X - tx);
        int ly = ds == null ? y + (h - 8) / 2 + 1 : y + 4 + 1;
        text(TextClip.fit(s, label, room), tx, ly, pal.text());
        if (ds != null) text(TextClip.fit(s, ds, room), tx, ly + LINE_H, pal.text3());
        hit(x, y, w, h, run);
        return h;
    }

    // ---- 钮 ----

    /** 主按钮(强调色底、白字、半径 4);悬停向白色走 15%。 */
    public void primary(String key, int x, int y, int w, int h, String label, boolean enabled, Runnable run) {
        float hv = hover(key, enabled && over(x, y, w, h));
        int base = enabled ? pal.accent() : PanelPalette.fade(pal.accent(), 0.4f);
        s.roundRect(x, y, w, h, 4f, NumenStyle.mixColor(base, 0xFFFFFFFF, 0.15f * hv), 0, 0f);
        int tw = s.textWidth(label);
        text(label, x + (w - tw) / 2, y + (h - 8) / 2 + 1, PanelPalette.ON_ACCENT);
        if (enabled) hit(x, y, w, h, run);
    }

    /** 输入框的框(原型 .summon .field):没有底、一圈 s3 发丝线、半径 4;聚焦时发丝线变深、外面一圈淡的。 */
    public void fieldBox(String key, int x, int y, int w, int h, boolean focused) {
        float f = hover(key + ":focus", focused);
        float hp = hairline();
        if (f > 0.01f) {
            s.roundRect(x - 2 * hp, y - 2 * hp, w + 4 * hp, h + 4 * hp, 4f + 2 * hp, 0,
                    PanelPalette.fade(pal.text(), 0.14f * f), 2 * hp);
        }
        s.roundRect(x, y, w, h, 4f, 0, NumenStyle.mixColor(pal.s3(), pal.text3(), f), hp);
    }
}
