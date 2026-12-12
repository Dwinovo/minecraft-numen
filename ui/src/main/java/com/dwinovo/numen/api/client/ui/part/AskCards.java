package com.dwinovo.numen.api.client.ui.part;

import com.dwinovo.numen.api.client.ui.Ease;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.KeyCodes;
import com.dwinovo.numen.api.client.ui.NumenStyle;
import com.dwinovo.numen.api.client.ui.NumenTheme;
import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.TextClip;
import com.dwinovo.numen.api.client.ui.TextWrap;
import com.dwinovo.numen.api.client.ui.Tween;
import com.dwinovo.numen.api.client.ui.frame.Frame;
import com.dwinovo.numen.api.client.ui.widget.TextField;
import com.dwinovo.numen.api.client.ui.widget.UiRoot;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * 对话流里她等你答复的卡,照原型:她要做一件要你点头的事(许可卡),和她问你一个问题(提问卡)。
 * 等着时是一块琥珀色的卡:抬头一行(图标与种类)、一句问话、一行说明,下面是按钮——许可是 拒绝/以后都允许/允许,
 * 点"拒绝"按钮行滑成一行理由输入与红色"拒绝";提问是带键号的选项,最后一行"其他…"点开是一个输入框与发送。
 * 答完整张卡收成一行(图标、结果、淡色的补充),收的时候正文折起来、一行结果长出来。
 *
 * <p>每张卡的动画与输入状态按"这张卡是谁"({@link Model#key})记着,对话每帧重排也接着走。
 * 同一时刻只有一个输入框(要么是某张许可卡的理由、要么是某张提问卡的"其他"),它的键盘事件由这里接。
 */
public final class AskCards {

    /** 收成一行时图标与字的颜色:成了、没成、平常。 */
    public enum Tone { OK, ERR, MUTED }

    /**
     * 收成一行时的样子。
     *
     * @param extra 淡色的补充;空串 = 没有
     */
    public record Summary(String icon, Tone tone, String main, String extra) {}

    /** 一张卡。{@link #key} 是"这张卡是谁":同一张卡每帧给同一个对象。 */
    public sealed interface Model permits Permission, Question, Settled {
        Object key();

        /** 还等着答复:画成展开的卡;否则收成一行。 */
        boolean pending();

        Summary summary();
    }

    /**
     * 许可卡。
     *
     * @param ask    那句问话(粗体)
     * @param sub    说明一行(涉及的东西与缘由);空串 = 没有
     * @param whyNot 理由输入框的占位字
     */
    public record Permission(Object key, boolean pending, String icon, String kind, String ask, String sub, String denyLabel,
                             String alwaysLabel, String allowLabel, String whyNot, Summary summary) implements Model {}

    /** 提问卡的一个选项;{@code description} 没有 = null 或空串。 */
    public record Option(String label, String description, boolean picked) {}

    /** 核对那一步里的一题:问的什么、答的什么。 */
    public record Reviewed(String question, String answer) {}

    /**
     * 提问卡。
     *
     * @param top       抬头那行(种类,在问某一题时带"第几题/共几题")
     * @param reviewing 最后一步:核对与提交
     * @param reviewed  核对时列出的每一题:问句一段、答案另起一段,都按卡宽折行
     * @param tellHer   "其他"输入框的占位字
     * @param multi     多选:选项下面有"下一步"
     */
    public record Question(Object key, boolean pending, String top, boolean reviewing, String reviewTitle,
                           List<Reviewed> reviewed, String submitLabel, String question, List<Option> options,
                           String otherLabel, String tellHer, boolean multi, String nextLabel, Summary summary)
            implements Model {}

    /** 一张早就答完、只剩一行结果的卡。 */
    public record Settled(Object key, Summary summary) implements Model {
        @Override
        public boolean pending() {
            return false;
        }
    }

    /** 主人在卡上做的事;{@code key} 是那张卡的 {@link Model#key}。 */
    public interface Listener {
        void deny(Object key, String reason);

        void allowAlways(Object key);

        void allowOnce(Object key);

        void pick(Object key, int option);

        void other(Object key, String text);

        void submit(Object key);

        void next(Object key);

        /** 现在不想答。 */
        void decline(Object key);

        /** 回上一题。 */
        void back(Object key);
    }

    // ---- 尺寸,照原型的 CSS ----
    private static final int LH = 10;
    private static final int PAD_T = 7, PAD_X = 8, PAD_B = 8;
    private static final int TOP_ROW = 11, TOP_GAP = 3;
    private static final int BTN_H = 18, BTN_GAP = 4;
    private static final int OPT_PAD_X = 6, OPT_PAD_Y = 4, OPT_GAP = 3, KEY = 12;
    private static final int SUM_H = 14;
    /** 核对那一步:答案前那个箭头占的宽、两题之间的空。 */
    private static final int REVIEW_MARK = 14, REVIEW_GAP = 5;
    private static final int MARGIN = 2;
    private static final float CARD_R = 5f;

    /** 一张卡的持久状态。 */
    private static final class State {
        /** 过渡的键名前缀:每张卡各记各的。 */
        final String id;
        /** 许可卡:在写拒绝的理由。 */
        boolean reasoning;
        /** 提问卡:在写"其他"。 */
        boolean other;

        State(int serial) {
            id = "askcard:" + serial + ":";
        }
    }

    private final Listener on;
    private final Supplier<Question> live;
    private final Supplier<NumenTheme.Colors> fieldColors;
    private final Map<Object, State> states = new HashMap<>();
    private final UiRoot ui = new UiRoot();
    private int serial;
    private TextField field;
    private State typingOwner;
    private Consumer<String> typingSubmit;
    private boolean fieldDrawn;
    private Consumer<Boolean> typingWatch = on -> { };

    /**
     * @param live        此刻挂着的提问,没有给 null。键到的时候才问:两帧之间连着按的键,每一下看到的都是上一下之后的那一题
     * @param fieldColors 卡里那个真输入框用的控件配色
     */
    public AskCards(Listener on, Supplier<Question> live, Supplier<NumenTheme.Colors> fieldColors) {
        this.on = on;
        this.live = live;
        this.fieldColors = fieldColors;
    }

    /** 卡里输入框的控件根:宿主往里装剪贴板与真输入框的工厂。 */
    public UiRoot inputRoot() {
        return ui;
    }

    /**
     * 卡里的输入框开始接字、不再接字时各叫一声。键盘只有一个去处:宿主自己的输入行在这段时间让出焦点,
     * 不然两边都当自己聚焦,打的字落进后画的那一个。
     */
    public void onTyping(Consumer<Boolean> watch) {
        this.typingWatch = watch;
    }

    /** 卡里的输入框收起来(宿主的输入行被点了):写到一半的不交。 */
    public void blur() {
        stopTyping();
    }

    /** 换会话或重置:状态都不要了。 */
    public void reset() {
        states.clear();
        stopTyping();
    }

    /** 开一帧。 */
    public void beginFrame() {
        fieldDrawn = false;
    }

    private State state(Model m) {
        return states.computeIfAbsent(m.key(), k -> new State(serial++));
    }

    private static float fold(Frame f, State st, Model m) {
        return f.anim(st.id + "fold", m.pending() ? 1f : 0f, Ease.T3, Tween.Curve.SHEET);
    }

    // ---- 文字 ----

    /** 粗体的样式记号。 */
    private static final String BOLD = "§l";

    private static List<String> wrap(IDrawSurface s, String text, int w) {
        return wrap(s, "", text, w);
    }

    /**
     * 按 {@code style} 这个样式折行,每一行带着它的记号、直接拿去画:量宽和画用的是同一段字。粗体比常体宽,
     * 按常体量出来的行画成粗体会伸出卡外。
     */
    private static List<String> wrap(IDrawSurface s, String style, String text, int w) {
        List<String> out = new ArrayList<>();
        for (String line : TextWrap.wrap(text, Math.max(8, w), t -> s.textWidth(style + t), 0)) out.add(style + line);
        return out.isEmpty() ? List.of("") : out;
    }

    // ---- 高度 ----

    /** 这张卡此刻占多高(含上下各 2 的外距);折叠的过程中是正文与一行结果之间的插值。 */
    public int height(Frame f, Model m, int w) {
        float k = fold(f, state(m), m);
        int body = k <= 0.001f ? 0 : bodyHeight(f.surface(), m, w - PAD_X * 2);
        return MARGIN * 2 + Math.round(body * k + SUM_H * (1f - k));
    }

    private static int bodyHeight(IDrawSurface s, Model m, int iw) {
        int h = PAD_T + TOP_ROW + TOP_GAP;
        if (m instanceof Permission p) {
            h += wrap(s, BOLD, p.ask(), iw).size() * LH;
            if (!p.sub().isEmpty()) h += 1 + wrap(s, p.sub(), iw).size() * LH;
            h += 7 + permButtonsH(s, p, iw);
        } else if (m instanceof Question q) {
            h += questionHeight(s, q, iw);
        }
        return h + PAD_B;
    }

    private static int questionHeight(IDrawSurface s, Question q, int iw) {
        int h = 0;
        if (q.reviewing()) {
            h += wrap(s, BOLD, q.reviewTitle(), iw).size() * LH + 6;
            for (Reviewed r : q.reviewed()) {
                h += (wrap(s, r.question(), iw).size() + wrap(s, r.answer(), iw - REVIEW_MARK).size()) * LH + REVIEW_GAP;
            }
            return h + 4 + BTN_H;
        }
        h += wrap(s, BOLD, q.question(), iw).size() * LH;
        h += 6;
        int textW = iw - OPT_PAD_X * 2 - KEY - 6;
        for (Option o : q.options()) {
            int lines = 1 + (described(o) ? wrap(s, o.description(), textW).size() : 0);
            h += OPT_PAD_Y * 2 + lines * LH + OPT_GAP;
        }
        h += OPT_PAD_Y * 2 + KEY;
        if (q.multi()) h += 4 + BTN_H;
        return h;
    }

    private static boolean described(Option o) {
        return o.description() != null && !o.description().isEmpty();
    }

    // ---- 画 ----

    public void draw(Frame f, Model m, int x, int y, int w) {
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        State st = state(m);
        int h = height(f, m, w);
        float k = fold(f, st, m);
        int cy = y + MARGIN, ch = h - MARGIN * 2;
        s.roundRect(x, cy, w, ch, CARD_R, PanelPalette.fade(pal.waiting(), 0.09f * k), PanelPalette.fade(pal.waiting(), 0.65f * k),
                f.hairline() * 2);
        f.pushClip(x, cy, w, ch);
        boolean live = m.pending() && k > 0.98f;
        if (k > 0.01f) {
            int iw = w - PAD_X * 2;
            int bx = x + PAD_X, by = cy + PAD_T;
            if (m instanceof Permission p) drawPermission(f, p, st, bx, by, iw, k, live);
            else if (m instanceof Question q) drawQuestion(f, q, st, bx, by, iw, k, live);
        }
        if (k < 0.99f) drawSummary(f, m.summary(), x + 5, cy + 2, w - 10, 1f - k);
        f.popClip();
    }

    /** 按钮:s2 底(悬停 s3)、主按钮强调色、拒绝红;高 18、半径 3。 */
    private static void button(Frame f, State st, String id, String label, int x, int y, int w, int base, int hover, int ink,
                               boolean on, float alpha, Runnable run) {
        IDrawSurface s = f.surface();
        float hv = f.hover(st.id + id, on && f.over(x, y, w, BTN_H));
        s.roundRect(x, y, w, BTN_H, 3f, PanelPalette.fade(NumenStyle.mixColor(base, hover, hv), alpha), 0, 0f);
        String clipped = TextClip.fit(s, label, w - 8);
        f.text(clipped, x + (w - s.textWidth(clipped)) / 2, NumenStyle.textTop(y, BTN_H), PanelPalette.fade(ink, alpha));
        if (on && alpha > 0.9f) f.hit(x, y, w, BTN_H, run);
    }

    private static void drawTop(Frame f, String icon, String label, int bx, int by, float a) {
        int amber = PanelPalette.fade(f.pal().waiting(), a);
        f.surface().drawIcon(icon, bx, by + 0.5f, 10, amber);
        f.text(label, bx + 14, NumenStyle.textTop(by, TOP_ROW), amber);
    }

    private void drawPermission(Frame f, Permission p, State st, int bx, int by, int iw, float a, boolean live) {
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        drawTop(f, p.icon(), p.kind(), bx, by, a);
        int y = by + TOP_ROW + TOP_GAP;
        for (String line : wrap(s, BOLD, p.ask(), iw)) {
            f.text(line, bx, y, PanelPalette.fade(pal.text(), a));
            y += LH;
        }
        if (!p.sub().isEmpty()) {
            y += 1;
            for (String line : wrap(s, p.sub(), iw)) {
                f.text(line, bx, y, PanelPalette.fade(pal.text2(), a));
                y += LH;
            }
        }
        y += 7;
        // 两排按钮叠在同一处:主排往左滑出去、淡掉,理由排从右边滑进来
        float r = f.anim(st.id + "reason", st.reasoning ? 1f : 0f, Ease.T3, Tween.Curve.SHEET);
        float mainA = a * (1f - r), reasonA = a * r;
        int mainDx = Math.round(-14 * r);
        boolean mainOn = live && !st.reasoning;
        String[] labels = {p.denyLabel(), p.alwaysLabel(), p.allowLabel()};
        Object key = p.key();
        int which = 0, rowY = y;
        for (int[] row : permButtonRows(s, p, iw)) {
            int bx2 = bx + mainDx;
            for (int bw : row) {
                final int k = which++;
                boolean primary = k == 2;
                String id = k == 0 ? "deny" : k == 1 ? "always" : "allow";
                Runnable run = k == 0 ? () -> beginReason(st, key) : k == 1 ? () -> on.allowAlways(key) : () -> on.allowOnce(key);
                button(f, st, id, labels[k], bx2, rowY, bw, primary ? pal.accent() : pal.s2(),
                        primary ? NumenStyle.mixColor(pal.accent(), 0xFFFFFFFF, 0.15f) : pal.s3(),
                        primary ? PanelPalette.ON_ACCENT : pal.text(), mainOn, mainA, run);
                bx2 += bw + BTN_GAP;
            }
            rowY += BTN_H + BTN_GAP;
        }
        if (reasonA > 0.02f) {
            int rdx = Math.round(14 * (1f - r));
            boolean active = live && st.reasoning;
            // 返回、理由输入、红色"拒绝"
            float hv = f.hover(st.id + "back", active && f.over(bx + rdx, y, BTN_H, BTN_H));
            s.roundRect(bx + rdx, y, BTN_H, BTN_H, 3f, PanelPalette.fade(pal.s1(), hv * reasonA), 0, 0f);
            s.drawIcon("left", bx + rdx + 4, y + 4, 10, PanelPalette.fade(pal.text2(), reasonA));
            if (active) f.hit(bx + rdx, y, BTN_H, BTN_H, () -> endReason(st));
            int dw = s.textWidth(p.denyLabel()) + 18;
            int fx = bx + rdx + BTN_H + BTN_GAP, fw = iw - BTN_H - BTN_GAP - dw - BTN_GAP;
            inputBox(f, st, fx, y, fw, reasonA, p.whyNot());
            button(f, st, "deny2", p.denyLabel(), bx + rdx + iw - dw, y, dw, pal.err(),
                    NumenStyle.mixColor(pal.err(), 0xFFFFFFFF, 0.15f), 0xFFFFFFFF, active, reasonA, () -> on.deny(key, typed()));
        }
    }

    /**
     * 三颗按钮怎么排(原型的 {@code .btn{flex:1}} 加不换行字):每颗不会窄过自己的字加两边 9 的内边距,有富余就均分、
     * 字长的先按字长定下、余下的再均分;一行放不下就换到下一行,不截字。
     */
    private static int[][] permButtonRows(IDrawSurface s, Permission p, int iw) {
        String[] labels = {p.denyLabel(), p.alwaysLabel(), p.allowLabel()};
        int[] min = new int[3];
        for (int i = 0; i < 3; i++) min[i] = s.textWidth(labels[i]) + 18;
        List<int[]> rows = new ArrayList<>();
        int from = 0;
        while (from < 3) {
            int to = from, used = 0;
            while (to < 3 && (to == from || used + BTN_GAP + min[to] <= iw)) {
                used += (to == from ? 0 : BTN_GAP) + min[to];
                to++;
            }
            rows.add(flexRow(min, from, to, iw));
            from = to;
        }
        return rows.toArray(new int[0][]);
    }

    /** 一行里 {@code from..to} 几颗平分 {@code iw}(扣掉间隙),放不下均分份额的按它的最小宽定下,余下的再分。 */
    static int[] flexRow(int[] min, int from, int to, int iw) {
        int n = to - from;
        int[] w = new int[n];
        boolean[] frozen = new boolean[n];
        int free = iw - BTN_GAP * (n - 1);
        boolean again = true;
        while (again) {
            again = false;
            int open = 0, avail = free;
            for (int i = 0; i < n; i++) {
                if (frozen[i]) avail -= min[from + i]; else open++;
            }
            if (open == 0) break;
            int share = avail / open;
            for (int i = 0; i < n; i++) {
                if (!frozen[i] && min[from + i] > share) {
                    frozen[i] = true;
                    again = true;
                }
            }
        }
        int open = 0, avail = free;
        for (int i = 0; i < n; i++) {
            if (frozen[i]) avail -= min[from + i]; else open++;
        }
        int used = 0, seen = 0;
        for (int i = 0; i < n; i++) {
            if (frozen[i]) {
                w[i] = min[from + i];
            } else {
                seen++;
                w[i] = seen == open ? avail - (avail / open) * (open - 1) : avail / open;
            }
            used += w[i];
        }
        w[n - 1] += iw - BTN_GAP * (n - 1) - used;   // 余下的零头给最后一颗,整行正好铺满
        return w;
    }

    private static int permButtonsH(IDrawSurface s, Permission p, int iw) {
        int rows = permButtonRows(s, p, iw).length;
        return rows * BTN_H + (rows - 1) * BTN_GAP;
    }

    /** 输入框:s2 底、半径 4、聚焦时描一圈强调色;真输入框摆在里面。 */
    private void inputBox(Frame f, State st, int x, int y, int w, float alpha, String placeholder) {
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        boolean focus = typingOwner == st && field != null && field.isFocused();
        s.roundRect(x, y, w, BTN_H, 4f, PanelPalette.fade(pal.s2(), alpha), focus ? PanelPalette.fade(pal.accent(), alpha) : 0,
                f.hairline() * 2);
        if (typingOwner == st && field != null) {
            field.placeholder(placeholder);
            field.setBounds(x + 8, y, Math.max(8, w - 16), BTN_H);
            ui.render(s, fieldColors.get(), -1, -1, f.now());
            fieldDrawn = true;
            f.hit(x, y, w, BTN_H, () -> { });
        }
    }

    private void drawQuestion(Frame f, Question q, State st, int bx, int by, int iw, float a, boolean live) {
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        Object key = q.key();
        drawTop(f, "q", q.top(), bx, by, a);
        int y = by + TOP_ROW + TOP_GAP;
        int accentHover = NumenStyle.mixColor(pal.accent(), 0xFFFFFFFF, 0.15f);
        if (q.reviewing()) {
            for (String line : wrap(s, BOLD, q.reviewTitle(), iw)) {
                f.text(line, bx, y, PanelPalette.fade(pal.text(), a));
                y += LH;
            }
            y += 6;
            for (Reviewed r : q.reviewed()) {
                for (String line : wrap(s, r.question(), iw)) {
                    f.text(line, bx, y, PanelPalette.fade(pal.text2(), a));
                    y += LH;
                }
                s.drawIcon("right", bx, y, 10, PanelPalette.fade(pal.ok(), a));
                for (String line : wrap(s, r.answer(), iw - REVIEW_MARK)) {
                    f.text(line, bx + REVIEW_MARK, y, PanelPalette.fade(pal.text(), a));
                    y += LH;
                }
                y += REVIEW_GAP;
            }
            y += 4;
            button(f, st, "submit", q.submitLabel(), bx, y, iw, pal.accent(), accentHover, PanelPalette.ON_ACCENT, live, a,
                    () -> on.submit(key));
            return;
        }
        for (String line : wrap(s, BOLD, q.question(), iw)) {
            f.text(line, bx, y, PanelPalette.fade(pal.text(), a));
            y += LH;
        }
        y += 6;
        float hp = f.hairline();
        int textW = iw - OPT_PAD_X * 2 - KEY - 6;
        int index = 0;
        for (Option o : q.options()) {
            List<String> dlines = described(o) ? wrap(s, o.description(), textW) : List.of();
            int oh = OPT_PAD_Y * 2 + (1 + dlines.size()) * LH;
            float hv = f.hover(st.id + "opt" + index, live && f.over(bx, y, iw, oh));
            int base = o.picked() ? PanelPalette.fade(pal.accent(), 0.16f) : NumenStyle.mixColor(pal.s2(), pal.s3(), hv);
            s.roundRect(bx, y, iw, oh, 4f, PanelPalette.fade(base, a), o.picked() ? PanelPalette.fade(pal.accent(), a) : 0, hp * 2);
            keyBox(f, bx + OPT_PAD_X, y + OPT_PAD_Y, index + 1, o.picked(), a);
            int tx = bx + OPT_PAD_X + KEY + 6;
            int ty = NumenStyle.textTop(y, oh, 1 + dlines.size(), LH);
            f.text(TextClip.fit(s, BOLD + o.label(), textW), tx, ty, PanelPalette.fade(pal.text(), a));
            int ly = ty + LH;
            for (String dl : dlines) {
                f.text(dl, tx, ly, PanelPalette.fade(pal.text2(), a));
                ly += LH;
            }
            final int pick = index;
            if (live) f.hit(bx, y, iw, oh, () -> pickOption(key, pick));
            y += oh + OPT_GAP;
            index++;
        }
        // "其他…":点开是输入框与发送
        int oh = OPT_PAD_Y * 2 + KEY;
        boolean typing = st.other;
        float tr = f.anim(st.id + "reason", typing ? 1f : 0f, Ease.T3, Tween.Curve.SHEET);
        float hv = f.hover(st.id + "other", live && !typing && f.over(bx, y, iw, oh));
        s.roundRect(bx, y, iw, oh, 4f, PanelPalette.fade(NumenStyle.mixColor(pal.s2(), pal.s3(), hv), a), 0, 0f);
        keyBox(f, bx + OPT_PAD_X, y + OPT_PAD_Y, index + 1, false, a);
        int tx = bx + OPT_PAD_X + KEY + 6;
        if (tr < 0.98f) {
            f.text(BOLD + q.otherLabel(), tx + Math.round(-10 * tr), NumenStyle.textTop(y, oh), PanelPalette.fade(pal.text(), a * (1f - tr)));
        }
        if (typing && tr > 0.02f) {
            int sendW = BTN_H + 6;
            int fy = y + (oh - BTN_H) / 2;
            int fx = tx + Math.round(10 * (1f - tr)), fw = bx + iw - OPT_PAD_X - sendW - BTN_GAP - fx;
            inputBox(f, st, fx, fy, fw, a * tr, q.tellHer());
            int sx = bx + iw - OPT_PAD_X - sendW;
            float shv = f.hover(st.id + "send", live && f.over(sx, fy, sendW, BTN_H));
            s.roundRect(sx, fy, sendW, BTN_H, 3f,
                    PanelPalette.fade(NumenStyle.mixColor(pal.accent(), 0xFFFFFFFF, 0.15f * shv), a * tr), 0, 0f);
            s.drawIcon("up", sx + (sendW - 10) / 2f, fy + 4, 10, PanelPalette.fade(PanelPalette.ON_ACCENT, a * tr));
            if (live) f.hit(sx, fy, sendW, BTN_H, () -> submitOther(key));
        } else if (live) {
            f.hit(bx, y, iw, oh, () -> beginOther(st, key));
        }
        y += oh;
        if (q.multi()) {
            y += 4;
            button(f, st, "next", q.nextLabel(), bx, y, iw, pal.accent(), accentHover, PanelPalette.ON_ACCENT, live, a,
                    () -> on.next(key));
        }
    }

    private static void keyBox(Frame f, int x, int y, int n, boolean picked, float a) {
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        s.roundRect(x, y, KEY, KEY, 3f, PanelPalette.fade(picked ? pal.accent() : pal.s1(), a), 0, 0f);
        String t = String.valueOf(n);
        f.text(t, x + (KEY - s.textWidth(t)) / 2 + 1, NumenStyle.textTop(y, KEY), PanelPalette.fade(picked ? PanelPalette.ON_ACCENT : pal.text2(), a));
    }

    /** 收成一行:图标、结果、淡色的补充(原型的 .cd)。 */
    private static void drawSummary(Frame f, Summary sum, int x, int y, int w, float a) {
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        int tone = switch (sum.tone()) {
            case OK -> pal.ok();
            case ERR -> pal.err();
            case MUTED -> pal.text2();
        };
        s.drawIcon(sum.icon(), x, y + 2, 10, PanelPalette.fade(tone, a));
        int tx = x + 15;
        String shown = TextClip.fit(s, sum.main(), w - 15);
        int ty = NumenStyle.textTop(y, SUM_H);
        f.text(shown, tx, ty, PanelPalette.fade(pal.text2(), a));
        if (!sum.extra().isEmpty()) {
            int ex = tx + s.textWidth(shown) + 5;
            if (x + w - ex > 12) f.text(TextClip.fit(s, sum.extra(), x + w - ex), ex, ty, PanelPalette.fade(pal.text3(), a));
        }
    }

    // ---- 动作 ----

    private void beginReason(State st, Object key) {
        st.reasoning = true;
        startTyping(st, text -> on.deny(key, text));
    }

    private void endReason(State st) {
        st.reasoning = false;
        stopTyping();
    }

    private void beginOther(State st, Object key) {
        st.other = true;
        startTyping(st, text -> {
            if (!text.isBlank()) on.other(key, text);
        });
    }

    private void pickOption(Object key, int i) {
        stopTyping();
        on.pick(key, i);
    }

    private void submitOther(Object key) {
        String text = typed();
        if (!text.isBlank()) {
            stopTyping();
            on.other(key, text);
        }
    }

    // ---- 输入 ----

    private void startTyping(State st, Consumer<String> submit) {
        stopTyping();
        ui.clear();
        field = ui.add(new TextField("", v -> { }).bare(true));
        ui.requestFocus(field);
        typingOwner = st;
        typingSubmit = submit;
        typingWatch.accept(true);
    }

    private void stopTyping() {
        boolean was = typing();
        if (typingOwner != null) {
            typingOwner.reasoning = false;
            typingOwner.other = false;
        }
        typingOwner = null;
        typingSubmit = null;
        field = null;
        ui.clear();
        if (was) typingWatch.accept(false);
    }

    private String typed() {
        return field == null || field.value() == null ? "" : field.value().trim();
    }

    /** 有个卡片输入框在接字。 */
    public boolean typing() {
        return typingOwner != null && field != null;
    }

    public boolean charTyped(char ch) {
        return typing() && ui.charTyped(ch);
    }

    /**
     * 键:在写时 Esc 退出输入、回车交出去;不在写时挂着提问的数字键选选项(第 n+1 个是"其他")、Esc 是现在不想答、
     * 左键回上一题(数字与左键只在输入行空着时)。返回是否吃掉了。
     */
    public boolean keyPressed(int keyCode, int modifiers, boolean composerEmpty) {
        if (typing()) {
            if (keyCode == KeyCodes.ESCAPE) {
                if (typingOwner.reasoning) endReason(typingOwner); else stopTyping();
                return true;
            }
            if (keyCode == KeyCodes.ENTER) {
                Consumer<String> submit = typingSubmit;
                String text = typed();
                if (submit != null && (typingOwner.reasoning || !text.isBlank())) {
                    submit.accept(text);
                    stopTyping();
                }
                return true;
            }
            return ui.keyPressed(keyCode, modifiers);
        }
        Question q = live.get();
        if (q == null || !q.pending()) return false;
        if (keyCode == KeyCodes.ESCAPE) {
            on.decline(q.key());
            return true;
        }
        if (!composerEmpty) return false;   // 输入行里已有字:数字与方向键是字与光标
        if (keyCode == KeyCodes.LEFT) {
            on.back(q.key());
            return true;
        }
        int digit = KeyCodes.digit(keyCode);
        if (digit > 0) {
            if (q.reviewing()) {
                if (digit == 1) on.submit(q.key());
                return true;
            }
            int options = q.options().size();
            if (digit <= options) {
                on.pick(q.key(), digit - 1);
                return true;
            }
            if (digit == options + 1) {
                State st = states.get(q.key());
                if (st != null) beginOther(st, q.key());
                return true;
            }
        }
        return false;
    }

    /** 点在卡里的真输入框上:交给它(挪光标)并返回 true;别的点击走登记在 {@link Frame} 里的可点处。 */
    public boolean clickField(double mx, double my) {
        return typing() && fieldDrawn && field.contains(mx, my) && ui.mouseClicked(mx, my, 0);
    }
}
