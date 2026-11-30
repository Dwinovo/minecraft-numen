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
 * 点"模型"在原地展开她能用的模型与思考档位(换模型、换档位只在这里)。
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
     * @param logo 厂家标志的图标名;没有 = null
     */
    public record Choice(String id, String name, String logo, boolean current) {}

    /**
     * 思考的一档。
     *
     * @param hollow 画成空心的圈("自动":不发任何思考参数,所以不是实心)
     */
    public record Step(String id, String label, boolean current, boolean hollow) {}

    /**
     * 她自己的那几行;群没有这一组。
     *
     * @param model        "模型"那行的值(型号加当前档位)
     * @param thinkWord    思考那一行左边的词
     * @param thinkCurrent 当前档位的名字
     * @param steps        她绑的这个型号提供的档位;不多于一档就不画思考那一行
     */
    public record Details(String personaLabel, String persona, String modelLabel, String model, String voiceLabel, String voice,
                          String permissionsLabel, String permissions, List<Choice> choices, String thinkWord,
                          String thinkCurrent, List<Step> steps) {}

    /**
     * @param key     这是谁的面板:头的动作、"模型"那行的换字过渡按它记
     * @param details 她自己的那几行;群是 null
     */
    public record Model(String key, Avatar.Model avatar, String name, String status, Details details, String closeTip) {}

    public interface Listener {
        void close();

        void pickModel(String choiceId);

        void pickThinking(String stepId);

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

    /** 一组行:人设、模型(点开是模型列表与思考档位)、声线、权限。返回这一组下面的纵坐标。 */
    private int rows(Frame f, Model m, int x, int y, int w, Listener on) {
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        Details d = m.details();
        float hp = f.hairline();
        // 展开的那一截:高度走 480,里面的东西的不透明度走 320(原型的 .coll)
        float models = f.anim("pane:models", modelsOpen ? 1f : 0f, Ease.T3, Tween.Curve.SHEET);
        float modelsFade = f.anim("pane:models:fade", modelsOpen ? 1f : 0f, Ease.T2, Tween.Curve.SHEET);
        boolean thinks = d.steps().size() > 1;
        // 模型名在放得下的宽度里折行(原型的 .pmi .nm),行高跟着字走;思考行的标签放不下也折
        int itemW = w - 6;
        int listH = 5 + (thinks ? thinkHeight(s, d, w) : 0);
        for (Choice c : d.choices()) listH += choiceHeight(choiceLines(s, c, itemW));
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
                int rh = choiceHeight(lines);
                choice(f, c, lines, x + 3, ly, itemW, rh, modelsFade, on);
                ly += rh;
            }
            if (thinks) thinking(f, d, x, ly + 3, w, modelsFade, on);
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

    /** 模型名折成几行:图标、勾和内边距之外的宽度。 */
    private static List<String> choiceLines(IDrawSurface s, Choice c, int rowW) {
        List<String> lines = TextWrap.wrap(c.name(), Math.max(8, rowW - 4 - 8 - 4 - 4 - 8 - 4), s::textWidth, 0);
        return lines.isEmpty() ? List.of("") : lines;
    }

    /** 原型的 .pmi:最矮 18;折行时是上下内边距 2、字的上下内边距 1、每行 10。 */
    private static int choiceHeight(List<String> lines) {
        return Math.max(18, 6 + lines.size() * 10);
    }

    private static void choice(Frame f, Choice c, List<String> lines, int x, int y, int w, int h, float fa, Listener on) {
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        float hv = f.hover("pane:pmi:" + c.id(), f.over(x, y, w, h));
        s.roundRect(x, y, w, h, 3f, PanelPalette.fade(pal.s1(), hv * fa), 0, 0f);
        int tx = x + 4;
        int ty = NumenStyle.textTop(y, h, lines.size(), 10);   // 图标与对勾 8 见方,与第一行字的墨迹同高同位
        if (c.logo() != null) f.icon(c.logo(), tx, ty, 8, PanelPalette.fade(c.current() ? pal.text() : pal.text2(), fa), 0f);
        tx += 8 + 4;
        float onT = f.anim("pane:pmi:on:" + c.id(), c.current() ? 1f : 0f, Ease.T1, Tween.Curve.SHEET);
        int nameColor = PanelPalette.fade(
                NumenStyle.mixColor(NumenStyle.mixColor(pal.text2(), pal.text(), hv), pal.text(), onT), fa);
        for (int i = 0; i < lines.size(); i++) f.text(lines.get(i), tx, ty + i * 10, nameColor);
        if (onT > 0.02f) f.icon("check", x + w - 4 - 8, ty, 8, PanelPalette.fade(pal.accent(), onT * fa), 0f);
        f.hit(x, y, w, h, () -> on.pickModel(c.id()), c.name());
    }

    /**
     * 思考行怎么排:标签与点并排、档名折到第二行、点掉到标签下面。原型的点最多五颗;加上"自动"那一圈之后"思考"这个词
     * 自己就放不下与点并排,这时点排到下一行,不叠在字上。
     */
    private enum ThinkLayout { BESIDE, WRAPPED, STACKED }

    private static ThinkLayout thinkLayout(IDrawSurface s, String word, String cur, int w, int boxW) {
        int room = w - 14 - boxW - 4;
        if (s.textWidth(word) > room) return ThinkLayout.STACKED;
        return s.textWidth(word + " " + cur) <= room ? ThinkLayout.BESIDE : ThinkLayout.WRAPPED;
    }

    private static int thinkContentH(ThinkLayout mode) {
        return switch (mode) {
            case BESIDE -> 11;
            case WRAPPED -> 22;
            case STACKED -> 11 + 3 + 11;
        };
    }

    private static int dotsWidth(int n) {
        return n * 7 + (n - 1) * 2 + 6;
    }

    /** 思考行占的高度(含上面的发丝线):原型的 .pthink 上 4、下 5,内容取标签与点里高的那个。 */
    private static int thinkHeight(IDrawSurface s, Details d, int w) {
        return 11 + thinkContentH(thinkLayout(s, d.thinkWord(), d.thinkCurrent(), w, dotsWidth(d.steps().size())));
    }

    /**
     * 思考档位:"思考"与一排点;当前档是一颗放大的实心点,空心的那一档画成一个圈。
     */
    private static void thinking(Frame f, Details d, int x, int y, int w, float fa, Listener on) {
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        float hp = f.hairline();
        s.roundRect(x, y - 3, w, hp, 0f, PanelPalette.fade(pal.hair(), fa), 0, 0f);
        List<Step> all = d.steps();
        int dot = 7, gap = 2, padX = 3;
        int boxW = dotsWidth(all.size()), boxH = 11;
        // 原型的 .pthink:左边"思考 + 档名"、右边点,中间至少 4;放不下档名就折到第二行,两边竖向居中
        String word = d.thinkWord(), cur = d.thinkCurrent();
        ThinkLayout mode = thinkLayout(s, word, cur, w, boxW);
        int labelH = mode == ThinkLayout.WRAPPED ? 22 : 11, contentH = thinkContentH(mode);
        int ly = y + 4 + (mode == ThinkLayout.STACKED ? 0 : (contentH - labelH) / 2);
        int lt = NumenStyle.textTop(ly, 11);   // 一行占 11 高
        f.text(word, x + 7, lt, PanelPalette.fade(pal.text(), fa));
        int curColor = PanelPalette.fade(pal.text3(), fa);
        int afterWord = x + 7 + s.textWidth(word + " ");
        switch (mode) {
            case BESIDE -> f.text(cur, afterWord, lt, curColor);
            case WRAPPED -> f.text(TextClip.fit(s, cur, w - 14 - boxW - 4), x + 7, lt + 11, curColor);
            case STACKED -> f.text(TextClip.fit(s, cur, w - 14 - s.textWidth(word + " ")), afterWord, lt, curColor);
        }
        int bx = x + w - 7 - boxW, by = y + 4 + (mode == ThinkLayout.STACKED ? 11 + 3 : (contentH - boxH) / 2) + 1;
        s.roundRect(bx, by, boxW, boxH, 6f, PanelPalette.fade(pal.s1(), fa), 0, 0f);
        for (int i = 0; i < all.size(); i++) {
            Step step = all.get(i);
            int dx = bx + padX + i * (dot + gap), dy = by + (boxH - dot) / 2;
            boolean hot = f.over(dx - 1, dy - 1, dot + 2, dot + 2);
            // 原型的 .dt::after:宽高 3→7 走 320 毫秒的弹簧曲线(冲过 7 再回来),颜色走 160
            float t = f.anim("pane:dot:" + step.id(), step.current() ? 1f : 0f, Ease.T2, Tween.Curve.SPRING);
            float size = 3f + 4f * t;
            float onC = f.anim("pane:dotc:" + step.id(), step.current() ? 1f : 0f, Ease.T1, Tween.Curve.SHEET);
            int color = PanelPalette.fade(NumenStyle.mixColor(
                    NumenStyle.mixColor(pal.text3(), pal.text2(), f.hover("pane:dh:" + step.id(), hot)), pal.text(), onC), fa);
            float ox = dx + (dot - size) / 2f, oy = dy + (dot - size) / 2f;
            if (step.hollow()) {
                s.roundRect(ox, oy, size, size, size / 2f, 0, color, Math.max(hp, 1f));
            } else {
                s.roundRect(ox, oy, size, size, size / 2f, color, 0, 0f);
            }
            f.hit(dx - 1, dy - 1, dot + 2, dot + 2, () -> on.pickThinking(step.id()), step.label());
        }
    }
}
