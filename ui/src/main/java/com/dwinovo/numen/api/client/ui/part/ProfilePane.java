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
import com.dwinovo.numen.api.client.ui.widget.Toggle;

import java.util.List;
import java.util.function.Consumer;

/**
 * 聊天页右边滑出来的资料面板,照原型的 {@code .pane}:大头像、名字、一行状态,下面是一节一节的内容({@link Section}),照给的顺序排。
 * 一节有两种:她自己的那几行({@link Details}:人设、模型、声线、权限,各是标题加一行省略的值;点"人设"或"模型"在原地展开可选项,
 * 换人设在人设名单里选,换模型在模型档案里选、思考档位是档案的一项),和一组一样的行({@link Group}):她的身体、她的联系人、群的成员与设置,
 * 都是"前面一张脸或一枚图标、两行字、行尾一样东西"——这块面板不知道一行是什么,点了哪一行只把它的标识报出去。
 *
 * <p>开没开、宽度走到哪由拼页的那一边管({@link #width});人设与模型列表展没展开是这块面板自己的事。
 */
public final class ProfilePane {

    public static final int WIDTH = 118;
    /** 组里一行的宽:面板两边各让 7。贴着一行开的菜单和它一样宽。 */
    public static final int ROW_W = WIDTH - 14;
    private static final int ICON = 10;
    private static final int ROW_H = 26;

    /**
     * 她能用的一个模型。
     *
     * @param detail 名字下面淡一些的一行(这份档案的思考档位);没有 = 空串
     * @param logo   厂家标志的图标名;没有 = null
     */
    public record Choice(String id, String name, String detail, String logo, boolean current) {}

    /** 面板里的一节。 */
    public sealed interface Section permits Details, Group {}

    /**
     * 她自己的那几行;群没有这一节。
     *
     * @param personaChoices 人设行展开后的可选项;标识是 {@code null} 的那一项是不绑人设
     * @param model          "模型"那行的值(她用的档案,带着它的思考档位)
     * @param choices        模型行展开后的可选项
     */
    public record Details(String personaLabel, String persona, List<Choice> personaChoices,
                          String modelLabel, String model, List<Choice> choices,
                          String voiceLabel, String voice, String permissionsLabel, String permissions) implements Section {}

    /** 一行的样子:平常、淡的(还没成的)、新增的入口(次级色,指着变亮)、危险的(失败色)。 */
    public enum Tone { NORMAL, FAINT, ADD, DANGER }

    /**
     * 一组里的一行。前面是一张脸、一枚图标或一个单选的圈(三选一,都没有就空着);行尾是一个开关、一个"更多"钮、一枚数字徽标、一截字
     * 或一枚朝下的箭头。
     *
     * @param id     这一行的标识:点它、点它的"更多"时报出去的就是它;null = 点不了
     * @param radio  单选的圈,选没选中;不是单选是 null
     * @param value  标题下面淡一些的一行;没有是 null
     * @param badge  行尾的一枚数字徽标;没有是 null
     * @param toggle 行尾的开关,开没开;没有开关是 null
     * @param more   行尾有一枚"更多"钮
     * @param tail   行尾的一截淡字(一个读出来的值);没有是 null
     * @param folded 这一行收起来了:不占高度、点不了;收与展之间有过渡,所以收起的行也留在组里
     * @param picks  行尾一枚朝下的箭头:点这一行是从几样里挑一样,标题下面那一行是此刻挑的
     */
    public record Item(String id, Avatar.Face face, String icon, Boolean radio, String title, String value, String badge,
                       Boolean toggle, boolean more, String tail, Tone tone, boolean folded, boolean picks) {

        /** 前面一张脸的一行。 */
        public static Item face(String id, Avatar.Face face, String title, String value) {
            return new Item(id, face, null, null, title, value, null, null, false, null, Tone.NORMAL, false, false);
        }

        /** 前面一枚图标的一行。 */
        public static Item icon(String id, String icon, String title, String value, Tone tone) {
            return new Item(id, null, icon, null, title, value, null, null, false, null, tone, false, false);
        }

        /** 前面一个单选的圈的一行。 */
        public static Item radio(String id, boolean on, String title, String value) {
            return new Item(id, null, null, on, title, value, null, null, false, null, Tone.NORMAL, false, false);
        }

        /** 行尾一个开关的一行。 */
        public static Item toggle(String id, boolean on, String title, String value) {
            return new Item(id, null, null, null, title, value, null, on, false, null, Tone.NORMAL, false, false);
        }

        /** 只是读出一个值的一行:点不了,行尾一截字。 */
        public static Item readout(String title, String value, String tail) {
            return new Item(null, null, null, null, title, value, null, null, false, tail, Tone.NORMAL, false, false);
        }

        public Item withBadge(String count) {
            return new Item(id, face, icon, radio, title, value, count, toggle, more, tail, tone, folded, picks);
        }

        public Item withMore() {
            return new Item(id, face, icon, radio, title, value, badge, toggle, true, tail, tone, folded, picks);
        }

        public Item withTone(Tone as) {
            return new Item(id, face, icon, radio, title, value, badge, toggle, more, tail, as, folded, picks);
        }

        /** 行尾再带一个开关。 */
        public Item withToggle(boolean on) {
            return new Item(id, face, icon, radio, title, value, badge, on, more, tail, tone, folded, picks);
        }

        /** 行尾带一枚朝下的箭头。 */
        public Item withPicks() {
            return new Item(id, face, icon, radio, title, value, badge, toggle, more, tail, tone, folded, true);
        }

        public Item withFolded(boolean away) {
            return new Item(id, face, icon, radio, title, value, badge, toggle, more, tail, tone, away, picks);
        }
    }

    /**
     * 一组行。
     *
     * @param title 这一组上面的名字;没有是 null
     * @param note  这一组下面一段淡字的说明;没有是 null
     */
    public record Group(String title, List<Item> items, String note) implements Section {}

    /**
     * @param key      这是谁的面板:头的动作、"模型"那行的换字过渡按它记
     * @param sections 头像下面的各节,从上到下
     * @param editTip  左上角那枚"改"的钮的提示;没有这枚钮是 null
     */
    public record Model(String key, Avatar.Model avatar, String name, String status, List<? extends Section> sections,
                        String closeTip, String editTip) {}

    public interface Listener {
        void close();

        void pickModel(String choiceId);

        /** 点了一行人设选项;{@code choiceId} 为 {@code null} 是不绑人设。 */
        default void pickPersona(String choiceId) {}

        void voice();

        void permissions();

        /** 点了一组里的一行;{@code (x, y)} 是这一行的左下角,要开的菜单贴着它。 */
        default void item(String id, int x, int y) {}

        /** 点了一行的"更多";{@code (x, y)} 是那枚钮的右下角。 */
        default void more(String id, int x, int y) {}

        /** 点了左上角的"改"。 */
        default void edit() {}
    }

    private boolean modelsOpen;
    private boolean personasOpen;
    private float scroll;
    private int content;
    /** 要滚到眼前的那一节(在 {@link Model#sections} 里的下标);没有是 -1。排过一帧、知道它在哪之后才动身。 */
    private int reveal = -1;
    /** 滚向那一节的一程:走着的时候滚动位置跟着它,滚轮一转就交还给滚轮。 */
    private final Tween glide = new Tween(0f);
    private boolean gliding;

    /** 把第 {@code section} 节滚到面板顶上,走 480 毫秒。 */
    public void reveal(int section) {
        reveal = section;
    }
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
        if (gliding) {
            scroll = glide.at(f.now());
            gliding = glide.running(f.now());
        }
        // 内容矮了(收起了几行、换了一位)之后,滚动位置跟着退回来
        scroll = Math.min(scroll, Math.max(0, content - ph));
        f.wheel(left, py, shown, ph, turns -> {
            gliding = false;
            scroll = Math.max(0f, Math.min(Math.max(0, content - ph), scroll - (float) turns * 20f));
        });
        int x = left + 7, w = ROW_W;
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
        // 关闭、改:钉在面板内容的两个上角,跟着内容一起滚(原型的 .px、.pe 在 .pane-in 里面)
        int cx = left + WIDTH - 5 - 18, cy = py + 5 - Math.round(scroll);
        float cH = f.hover("pane:close", f.over(cx, cy, 18, 18));
        s.roundRect(cx, cy, 18, 18, 3f, PanelPalette.fade(pal.s1(), cH), 0, 0f);
        f.icon("x", cx + 4, cy + 4, ICON, NumenStyle.mixColor(pal.text2(), pal.text(), cH), 0f);
        f.hit(cx, cy, 18, 18, on::close, m.closeTip());

        if (m.editTip() != null) {
            int ex = left + 5, ey = cy;
            float eH = f.hover("pane:edit", f.over(ex, ey, 18, 18));
            s.roundRect(ex, ey, 18, 18, 3f, PanelPalette.fade(pal.s1(), eH), 0, 0f);
            f.icon("edit", ex + 4, ey + 4, ICON, NumenStyle.mixColor(pal.text2(), pal.text(), eH), 0f);
            f.hit(ex, ey, 18, 18, on::edit, m.editTip());
        }
        int revealTop = -1;
        for (int i = 0; i < m.sections().size(); i++) {
            Section section = m.sections().get(i);
            if (i == reveal) revealTop = y + Math.round(scroll) - py - 6;
            y = section instanceof Details d ? rows(f, m.key(), d, x, y, w, on)
                    : group(f, m.key() + ":" + i, (Group) section, x, y, w, on);
        }
        content = (y + Math.round(scroll)) - py;
        if (revealTop >= 0) {
            glide.snap(scroll);
            glide.to(Math.min(revealTop, Math.max(0, content - ph)), f.ms(Ease.T3), f.now());
            gliding = true;
        }
        reveal = -1;
        f.popClip();
    }

    /** 一组行:人设、模型(两者点开都是列表)、声线、权限。返回这一组下面的纵坐标。 */
    private int rows(Frame f, String key, Details d, int x, int y, int w, Listener on) {
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        float hp = f.hairline();
        // 展开的那一截:高度走 480,里面的东西的不透明度走 320(原型的 .coll)
        float personas = f.anim("pane:personas", personasOpen ? 1f : 0f, Ease.T3, Tween.Curve.SHEET);
        float personasFade = f.anim("pane:personas:fade", personasOpen ? 1f : 0f, Ease.T2, Tween.Curve.SHEET);
        float models = f.anim("pane:models", modelsOpen ? 1f : 0f, Ease.T3, Tween.Curve.SHEET);
        float modelsFade = f.anim("pane:models:fade", modelsOpen ? 1f : 0f, Ease.T2, Tween.Curve.SHEET);
        // 名字在放得下的宽度里折行(原型的 .pmi .nm),行高跟着字走
        int itemW = w - 6;
        int listH = 5;
        for (Choice c : d.choices()) listH += choiceHeight(c, choiceLines(s, c, itemW));
        int personaListH = 5;
        for (Choice c : d.personaChoices()) personaListH += choiceHeight(c, choiceLines(s, c, itemW));
        int unfolded = Math.round(listH * Ease.sheet(1f) * models);
        int personaUnfolded = Math.round(personaListH * Ease.sheet(1f) * personas);
        int total = ROW_H * 4 + personaUnfolded + unfolded;
        s.roundRect(x, y, w, total, 4f, pal.s1(), 0, 0f);
        f.pushClip(x, y, w, total);

        row(f, "set", "person", d.personaLabel(), d.persona(), 1f, x, y, w, personas, () -> {
            personasOpen = !personasOpen;
            if (personasOpen) modelsOpen = false;
        });
        y += ROW_H;
        if (personaUnfolded > 0) {
            f.pushClip(x, y, w, personaUnfolded);
            int ly = y + 2;
            for (Choice c : d.personaChoices()) {
                List<String> lines = choiceLines(s, c, itemW);
                int rh = choiceHeight(c, lines);
                choice(f, "pane:ppi:" + c.id(), c, lines, x + 3, ly, itemW, rh, personasFade, on::pickPersona);
                ly += rh;
            }
            f.popClip();
            y += personaUnfolded;
        }

        TextSwap swap = modelLineSwap.computeIfAbsent(key, k -> new TextSwap(d.model()));
        String modelLine = swap.text(d.model(), f.now(), f.reducedMotion());
        s.roundRect(x + 26, y, w - 26, hp, 0f, pal.hair(), 0, 0f);
        row(f, "model", "spark", d.modelLabel(), modelLine, swap.alpha(f.now()), x, y, w, models, () -> {
            modelsOpen = !modelsOpen;
            if (modelsOpen) personasOpen = false;
        });
        y += ROW_H;
        if (unfolded > 0) {
            f.pushClip(x, y, w, unfolded);
            int ly = y + 2;
            for (Choice c : d.choices()) {
                List<String> lines = choiceLines(s, c, itemW);
                int rh = choiceHeight(c, lines);
                choice(f, "pane:pmi:" + c.id(), c, lines, x + 3, ly, itemW, rh, modelsFade, on::pickModel);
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

    /**
     * 一组行:上面的名字、一块淡底里的各行(行间一道发丝线)、下面的说明。收起的行不占高度:收与展之间高度走 480、
     * 里面的东西的不透明度走 320(原型的 .coll)。返回这一组下面的纵坐标。
     */
    private static int group(Frame f, String key, Group g, int x, int y, int w, Listener on) {
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        if (g.title() != null) {
            f.text(TextClip.fit(s, g.title(), w - 14), x + 7, NumenStyle.textTop(y, 11), pal.text2());
            y += 11 + 3;
        }
        if (!g.items().isEmpty()) {
            int[] heights = new int[g.items().size()];
            int total = 0;
            for (int i = 0; i < heights.length; i++) {
                float open = f.anim("pane:item:open:" + key + ":" + i, g.items().get(i).folded() ? 0f : 1f, Ease.T3, Tween.Curve.SHEET);
                heights[i] = Math.round(ROW_H * open);
                total += heights[i];
            }
            s.roundRect(x, y, w, total, 4f, pal.s1(), 0, 0f);
            f.pushClip(x, y, w, total);
            for (int i = 0; i < heights.length; i++) {
                Item it = g.items().get(i);
                float shown = f.anim("pane:item:shown:" + key + ":" + i, it.folded() ? 0f : 1f, Ease.T2, Tween.Curve.SHEET);
                if (heights[i] > 0) {
                    f.pushClip(x, y, w, heights[i]);
                    s.pushAlpha(shown);
                    if (i > 0) s.roundRect(x + 26, y, w - 26, f.hairline(), 0f, pal.hair(), 0, 0f);
                    item(f, key + ":" + i, it, x, y, w, on);
                    s.popAlpha();
                    f.popClip();
                }
                y += heights[i];
            }
            f.popClip();
        }
        if (g.note() != null) y += 5 + PageKit.paragraph(f, x + 3, y + 5, w - 6, g.note(), pal.text3());
        return y + 8;
    }

    /** 一组里的一行,见 {@link Item}。 */
    private static void item(Frame f, String key, Item it, int x, int y, int w, Listener on) {
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        int h = ROW_H;
        boolean can = it.id() != null && !it.folded();
        float hv = f.hover("pane:item:" + key, can && f.over(x, y, w, h));
        if (can) s.roundRect(x, y, w, h, 0f, PanelPalette.fade(pal.s1(), hv), 0, 0f);
        int ink = switch (it.tone()) {
            case NORMAL -> pal.text();
            case FAINT -> pal.text3();
            case ADD -> NumenStyle.mixColor(pal.text2(), pal.text(), hv);
            case DANGER -> pal.err();
        };
        int sq = 13, sx = x + 7, sy = y + (h - sq) / 2;
        if (it.face() != null) {
            if (it.tone() == Tone.FAINT) s.pushAlpha(0.5f);
            it.face().flat(s, sx + 1, sy + 1, 10);
            if (it.tone() == Tone.FAINT) s.popAlpha();
        } else if (it.icon() != null) {
            f.icon(it.icon(), sx + 2, sy + 2, 9, ink, 0f);
        } else if (it.radio() != null) {
            float sel = f.anim("pane:item:on:" + key, it.radio() ? 1f : 0f, Ease.T1, Tween.Curve.SHEET);
            s.roundRect(sx + 2, sy + 2, 9, 9, 4.5f, 0, NumenStyle.mixColor(pal.text3(), pal.text(), sel), f.hairline());
            if (sel > 0.02f) {
                float d = 4f * sel;
                s.roundRect(sx + 6.5f - d / 2f, sy + 6.5f - d / 2f, d, d, d / 2f, PanelPalette.fade(pal.text(), sel), 0, 0f);
            }
        }
        // 行尾:开关、"更多"钮、徽标、一截字,各占各的宽
        int right = x + w - 7;
        if (it.toggle() != null) {
            float knob = f.anim("pane:item:knob:" + key, it.toggle() ? 1f : 0f, Ease.T1, Tween.Curve.SHEET);
            right -= Toggle.W;
            Toggle.paint(s, pal.s3(), pal.text(), pal.solid(), right, y + (h - Toggle.H) / 2, knob, true);
            right -= 4;
        }
        int moreX = 0;
        if (it.more()) {
            right -= 14;
            moreX = right;
            right -= 2;
        }
        if (it.badge() != null) {
            int bw = Math.max(12, s.textWidth(it.badge()) + 6);
            right -= bw;
            s.roundRect(right, y + (h - 12) / 2, bw, 12, 6f, pal.s3(), 0, 0f);
            f.text(it.badge(), right + (bw - s.textWidth(it.badge())) / 2, NumenStyle.textTop(y + (h - 12) / 2, 12), pal.text());
            right -= 4;
        }
        if (it.picks()) {
            right -= ICON;
            f.icon("down", right, y + (h - ICON) / 2, ICON, pal.text3(), 0f);
            right -= 4;
        }
        if (it.tail() != null) {
            right -= s.textWidth(it.tail());
            f.text(it.tail(), right, NumenStyle.textTop(y, h), pal.text2());
            right -= 4;
        }
        int tx = x + 7 + sq + 6, room = Math.max(8, right - tx);
        int ty = NumenStyle.textTop(y, h, it.value() == null ? 1 : 2, 11);
        f.text(TextClip.fit(s, it.title(), room), tx, ty, ink);
        if (it.value() != null) f.text(TextClip.fit(s, it.value(), room), tx, ty + 11, pal.text3());
        if (can) f.hit(x, y, w, h, () -> on.item(it.id(), x, y + h));
        if (it.more()) {
            int bx = moreX, by = y + (h - 14) / 2;
            float mh = f.hover("pane:item:more:" + key, f.over(bx, by, 14, 14));
            s.roundRect(bx, by, 14, 14, 3f, PanelPalette.fade(pal.s2(), mh), 0, 0f);
            f.icon("more", bx + 2, by + 2, ICON, NumenStyle.mixColor(pal.text2(), pal.text(), mh), 0f);
            f.hit(bx, by, 14, 14, () -> on.more(it.id(), bx + 14, by + 14));
        }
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

    private static void choice(Frame f, String hoverKey, Choice c, List<String> lines, int x, int y, int w, int h, float fa,
                               Consumer<String> pick) {
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        float hv = f.hover(hoverKey, f.over(x, y, w, h));
        s.roundRect(x, y, w, h, 3f, PanelPalette.fade(pal.s1(), hv * fa), 0, 0f);
        int tx = x + 4;
        int ty = NumenStyle.textTop(y, h, choiceRows(c, lines), 10);   // 图标与对勾 8 见方,与第一行字的墨迹同高同位
        if (c.logo() != null) f.icon(c.logo(), tx, ty, 8, PanelPalette.fade(c.current() ? pal.text() : pal.text2(), fa), 0f);
        tx += 8 + 4;
        float onT = f.anim(hoverKey + ":on", c.current() ? 1f : 0f, Ease.T1, Tween.Curve.SHEET);
        int nameColor = PanelPalette.fade(
                NumenStyle.mixColor(NumenStyle.mixColor(pal.text2(), pal.text(), hv), pal.text(), onT), fa);
        for (int i = 0; i < lines.size(); i++) f.text(lines.get(i), tx, ty + i * 10, nameColor);
        if (!c.detail().isEmpty()) {
            f.text(TextClip.fit(s, c.detail(), choiceTextW(w)), tx, ty + lines.size() * 10, PanelPalette.fade(pal.text3(), fa));
        }
        if (onT > 0.02f) f.icon("check", x + w - 4 - 8, ty, 8, PanelPalette.fade(pal.accent(), onT * fa), 0f);
        f.hit(x, y, w, h, () -> pick.accept(c.id()), c.detail().isEmpty() ? c.name() : c.name() + " · " + c.detail());
    }
}
