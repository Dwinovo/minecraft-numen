package com.dwinovo.numen.api.client.ui.part;

import com.dwinovo.numen.api.client.ui.Ease;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.NumenStyle;
import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.TextClip;
import com.dwinovo.numen.api.client.ui.TextSwap;
import com.dwinovo.numen.api.client.ui.TextWrap;
import com.dwinovo.numen.api.client.ui.Tween;
import com.dwinovo.numen.api.client.ui.frame.Frame;

import java.util.List;

/**
 * 聊天页右边滑出来的资料面板,照原型的 {@code .pane}:大头像、名字、一行状态,下面一组行——人设、模型、声线、权限,各是标题加一行省略的值。
 * 点"模型"在原地展开她能用的模型档案(换模型只在这里;思考档位是档案的一项,在档案里选)。
 *
 * <p>开没开、宽度走到哪由拼页的那一边管({@link #width});模型列表展没展开是这块面板自己的事。
 */
public final class ProfilePane {

    public static final int WIDTH = 118;
    private static final int ICON = 10;
    private static final int ROW_H = 26;

    /**
     * 她能用的一个模型。
     *
     * @param detail 名字下面淡一些的一行(这份档案的思考档位);没有 = 空串
     * @param logo   厂家标志的图标名;没有 = null
     */
    public record Choice(String id, String name, String detail, String logo, boolean current) {}

    /**
     * 她自己的那几行;群没有这一组。
     *
     * @param model "模型"那行的值(她用的档案,带着它的思考档位)
     */
    public record Details(String personaLabel, String persona, String modelLabel, String model, String voiceLabel, String voice,
                          String permissionsLabel, String permissions, List<Choice> choices) {}

    /**
     * @param key     这是谁的面板:头的动作、"模型"那行的换字过渡按它记
     * @param details 她自己的那几行;群是 null
     */
    public record Model(String key, Avatar.Model avatar, String name, String status, Details details, String closeTip) {}

    public interface Listener {
        void close();

        void pickModel(String choiceId);

        void voice();

        void permissions();
    }

    private boolean modelsOpen;
    private float scroll;
    private int content;
    /** "模型"那行的值换了:换字过渡(原型的 swapText)。按面板是谁的各记一份。 */
    private final java.util.Map<String, TextSwap> modelLineSwap = new java.util.HashMap<>();

    /** 面板这一帧的宽:开与关之间走 480 毫秒。 */
    public static float width(Frame f, boolean open) {
        return WIDTH * f.anim("pane:open", open ? 1f : 0f, Ease.T3, Tween.Curve.SHEET);
    }

    /** 画在面板 {@code (px, py)} 起、{@code pw × ph} 的右边那一截里;{@code paneW} 是这一帧的宽。 */
    public void render(Frame f, Model m, int px, int py, int pw, int ph, float paneW, Listener on) {
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        float hp = f.hairline();
        int shown = Math.round(paneW);
        int left = px + pw - shown;
        s.roundRect(left, py, hp, ph, 0f, pal.hair(), 0, 0f);
        f.pushClip(left, py, shown, ph);
        f.hit(left, py, shown, ph, () -> { });   // 空白处也吞掉点击,不落到后面
        f.wheel(left, py, shown, ph, turns -> scroll = Math.max(0f, Math.min(Math.max(0, content - ph), scroll - (float) turns * 20f)));
        int x = left + 7, w = WIDTH - 14;
        int y = py + 6 - Math.round(scroll);

        // 头像、名字、状态
        int headTop = y + 14;
        int headX = left + WIDTH / 2 - 20;
        boolean overHead = f.over(left, headTop - 6, WIDTH, 40 + 6 + 3 + 22 + 8);
        Avatar.draw(f, m.avatar(), "pane:" + m.key(), headX, headTop, 40, overHead ? Avatar.lookAt(f, headX, headTop, 40) : null);
        String nm = "§l" + TextClip.fit(s, m.name(), w);
        f.text(nm, left + (WIDTH - s.textWidth(nm)) / 2, NumenStyle.textTop(headTop + 40 + 3, 11), pal.text());
        String status = TextClip.fit(s, m.status(), w);
        f.text(status, left + (WIDTH - s.textWidth(status)) / 2, NumenStyle.textTop(headTop + 40 + 3 + 11 + 3, 11), pal.text2());
        y = headTop + 40 + 3 + 11 + 3 + 11 + 8 + 6;
        // 关闭
        int cx = left + WIDTH - 5 - 18, cy = py + 5;
        float cH = f.hover("pane:close", f.over(cx, cy, 18, 18));
        s.roundRect(cx, cy, 18, 18, 3f, PanelPalette.fade(pal.s1(), cH), 0, 0f);
        f.icon("x", cx + 4, cy + 4, ICON, NumenStyle.mixColor(pal.text2(), pal.text(), cH), 0f);
        f.hit(cx, cy, 18, 18, on::close, m.closeTip());

        if (m.details() != null) y = rows(f, m, x, y, w, on);
        content = (y + Math.round(scroll)) - py;
        f.popClip();
    }

    /** 一组行:人设、模型(点开是模型列表)、声线、权限。返回这一组下面的纵坐标。 */
    private int rows(Frame f, Model m, int x, int y, int w, Listener on) {
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        Details d = m.details();
        float hp = f.hairline();
        // 展开的那一截:高度走 480,里面的东西的不透明度走 320(原型的 .coll)
        float models = f.anim("pane:models", modelsOpen ? 1f : 0f, Ease.T3, Tween.Curve.SHEET);
        float modelsFade = f.anim("pane:models:fade", modelsOpen ? 1f : 0f, Ease.T2, Tween.Curve.SHEET);
        // 模型名在放得下的宽度里折行(原型的 .pmi .nm),行高跟着字走
        int itemW = w - 6;
        int listH = 5;
        for (Choice c : d.choices()) listH += choiceHeight(c, choiceLines(s, c, itemW));
        int unfolded = Math.round(listH * Ease.sheet(1f) * models);
        int total = ROW_H * 4 + unfolded;
        s.roundRect(x, y, w, total, 4f, pal.s1(), 0, 0f);
        f.pushClip(x, y, w, total);

        row(f, "set", "person", d.personaLabel(), d.persona(), 1f, x, y, w, 0f, null);
        y += ROW_H;

        TextSwap swap = modelLineSwap.computeIfAbsent(m.key(), k -> new TextSwap(d.model()));
        String modelLine = swap.text(d.model(), f.now(), f.reducedMotion());
        s.roundRect(x + 26, y, w - 26, hp, 0f, pal.hair(), 0, 0f);
        row(f, "model", "spark", d.modelLabel(), modelLine, swap.alpha(f.now()), x, y, w, models, () -> modelsOpen = !modelsOpen);
        y += ROW_H;
        if (unfolded > 0) {
            f.pushClip(x, y, w, unfolded);
            int ly = y + 2;
            for (Choice c : d.choices()) {
                List<String> lines = choiceLines(s, c, itemW);
                int rh = choiceHeight(c, lines);
                choice(f, c, lines, x + 3, ly, itemW, rh, modelsFade, on);
                ly += rh;
            }
            f.popClip();
            y += unfolded;
        }

        s.roundRect(x + 26, y, w - 26, hp, 0f, pal.hair(), 0, 0f);
        row(f, "voice", "wave", d.voiceLabel(), d.voice(), 1f, x, y, w, 0f, on::voice);
        y += ROW_H;
        s.roundRect(x + 26, y, w - 26, hp, 0f, pal.hair(), 0, 0f);
        row(f, "perm", "shield", d.permissionsLabel(), d.permissions(), 1f, x, y, w, 0f, on::permissions);
        y += ROW_H;
        f.popClip();
        return y + 8;
    }

    /** 一行:左边 13 的小图标格、两行字(标题、单行省略的值)、右边的箭头(模型行点开时转 90°)。 */
    private static void row(Frame f, String key, String icon, String title, String value, float valueA, int x, int y, int w,
                            float openT, Runnable run) {
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        int h = ROW_H;
        float hv = f.hover("pane:li:" + key, run != null && f.over(x, y, w, h));
        if (run != null) s.roundRect(x, y, w, h, 0f, PanelPalette.fade(pal.s1(), hv), 0, 0f);
        int sq = 13, sx = x + 7, sy = y + (h - sq) / 2;
        f.icon(icon, sx + 2, sy + 2, 9, pal.text(), 0f);
        int tx = x + 7 + sq + 6, right = x + w - 7 - (run != null ? 10 + 6 : 0);
        int ty = NumenStyle.textTop(y, h, 2, 11);
        f.text(TextClip.fit(s, title, right - tx), tx, ty, pal.text());
        f.text(TextClip.fit(s, value, right - tx), tx, ty + 11, PanelPalette.fade(pal.text3(), valueA));
        if (run != null) {
            f.icon("right", x + w - 7 - 10, y + (h - 10) / 2, 10, pal.text3(), 90f * openT);
            f.hit(x, y, w, h, run);
        }
    }

    /** 一个模型的字放得下的宽度:图标、勾和内边距之外。 */
    private static int choiceTextW(int rowW) {
        return Math.max(8, rowW - 4 - 8 - 4 - 4 - 8 - 4);
    }

    /** 模型名折成几行。 */
    private static List<String> choiceLines(IDrawSurface s, Choice c, int rowW) {
        List<String> lines = TextWrap.wrap(c.name(), choiceTextW(rowW), s::textWidth, 0);
        return lines.isEmpty() ? List.of("") : lines;
    }

    /** 这个模型一共几行字:名字的几行,加上有的话下面那一行。 */
    private static int choiceRows(Choice c, List<String> lines) {
        return lines.size() + (c.detail().isEmpty() ? 0 : 1);
    }

    /** 原型的 .pmi:最矮 18;折行时是上下内边距 2、字的上下内边距 1、每行 10。 */
    private static int choiceHeight(Choice c, List<String> lines) {
        return Math.max(18, 6 + choiceRows(c, lines) * 10);
    }

    private static void choice(Frame f, Choice c, List<String> lines, int x, int y, int w, int h, float fa, Listener on) {
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        float hv = f.hover("pane:pmi:" + c.id(), f.over(x, y, w, h));
        s.roundRect(x, y, w, h, 3f, PanelPalette.fade(pal.s1(), hv * fa), 0, 0f);
        int tx = x + 4;
        int ty = NumenStyle.textTop(y, h, choiceRows(c, lines), 10);   // 图标与对勾 8 见方,与第一行字的墨迹同高同位
        if (c.logo() != null) f.icon(c.logo(), tx, ty, 8, PanelPalette.fade(c.current() ? pal.text() : pal.text2(), fa), 0f);
        tx += 8 + 4;
        float onT = f.anim("pane:pmi:on:" + c.id(), c.current() ? 1f : 0f, Ease.T1, Tween.Curve.SHEET);
        int nameColor = PanelPalette.fade(
                NumenStyle.mixColor(NumenStyle.mixColor(pal.text2(), pal.text(), hv), pal.text(), onT), fa);
        for (int i = 0; i < lines.size(); i++) f.text(lines.get(i), tx, ty + i * 10, nameColor);
        if (!c.detail().isEmpty()) {
            f.text(TextClip.fit(s, c.detail(), choiceTextW(w)), tx, ty + lines.size() * 10, PanelPalette.fade(pal.text3(), fa));
        }
        if (onT > 0.02f) f.icon("check", x + w - 4 - 8, ty, 8, PanelPalette.fade(pal.accent(), onT * fa), 0f);
        f.hit(x, y, w, h, () -> on.pickModel(c.id()), c.detail().isEmpty() ? c.name() : c.name() + " · " + c.detail());
    }
}
