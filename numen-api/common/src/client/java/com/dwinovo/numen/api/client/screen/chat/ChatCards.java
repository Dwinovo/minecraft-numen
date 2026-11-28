package com.dwinovo.numen.api.client.screen.chat;

import com.dwinovo.numen.api.agent.tool.Asking;
import com.dwinovo.numen.api.agent.tool.Questions;
import com.dwinovo.numen.api.client.consent.ConsentCards;
import com.dwinovo.numen.api.client.consent.ConsentMessage;
import com.dwinovo.numen.api.client.data.ClientPrefs;
import com.dwinovo.numen.api.client.screen.settings.HostThemeColors;
import com.dwinovo.numen.api.client.ui.Ease;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.KeyCodes;
import com.dwinovo.numen.api.client.ui.NumenStyle;
import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.TextWrap;
import com.dwinovo.numen.api.client.ui.Tween;
import com.dwinovo.numen.api.client.ui.mc.McTextInput;
import com.dwinovo.numen.api.client.ui.mc.VectorTextures;
import com.dwinovo.numen.api.client.ui.widget.TextField;
import com.dwinovo.numen.api.client.ui.widget.UiRoot;
import com.dwinovo.numen.api.data.ModLanguageData;
import com.dwinovo.numen.api.network.payload.ConsentRequestPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * 对话流里的两种卡,照原型:她要做一件要你点头的事(许可卡),和她问你一个问题(提问卡)。
 * 等着时是一块琥珀色的卡:抬头一行(图标与种类)、一句问话、一行说明,下面是按钮——许可是 拒绝/以后都允许/允许,
 * 点"拒绝"按钮行滑成一行理由输入与红色"拒绝";提问是带键号的选项,最后一行"其他…"点开是一个输入框与发送。
 * 答完整张卡收成一行(图标、结果、淡色的补充),收的时候正文折起来、一行结果长出来。
 *
 * <p>每张卡的动画与输入状态按"这张卡是谁"({@link Source} 里的那个对象)记着,对话每帧重排也接着走。
 * 同一时刻只有一个输入框(要么是某张许可卡的理由、要么是某张提问卡的"其他"),它的键盘事件由这里接。
 */
final class ChatCards {

    /** 一张卡的来源。 */
    sealed interface Source permits Perm, Ask, Done {}

    /** 她等着主人点头的一件事(挂着的或答完了的)。 */
    record Perm(ConsentCards.Card card) implements Source {}

    /** 她此刻挂着的提问。 */
    record Ask(Asking asking) implements Source {}

    /** 一张已经收成一行的卡:记录里答过的提问。{@code key} 区分同一会话里的各张。 */
    record Done(String key, String text) implements Source {}

    // ---- 尺寸,照原型的 CSS ----
    private static final int LH = 10;
    private static final int PAD_T = 7, PAD_X = 8, PAD_B = 8;
    private static final int TOP_ROW = 11, TOP_GAP = 3;
    private static final int BTN_H = 18, BTN_GAP = 4;
    private static final int OPT_PAD_X = 6, OPT_PAD_Y = 4, OPT_GAP = 3, KEY = 12;
    private static final int SUM_H = 14;
    private static final int MARGIN = 2;
    private static final float CARD_R = 5f;

    /** 一张卡的持久状态。 */
    private static final class State {
        final Tween fold;
        final Tween reason = new Tween(0f);
        final Map<String, Tween> hover = new HashMap<>();
        /** 许可卡:在写拒绝的理由。 */
        boolean reasoning;
        /** 提问卡:在写"其他"。 */
        boolean other;

        State(boolean pending) {
            fold = new Tween(pending ? 1f : 0f);
        }
    }

    private record Hit(int x, int y, int w, int h, Runnable run) {
        boolean has(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    private final Map<Object, State> states = new HashMap<>();
    private final List<Hit> hits = new ArrayList<>();
    private final UiRoot ui = new UiRoot();
    private TextField field;
    private State typingOwner;
    private Consumer<String> typingSubmit;
    private boolean fieldDrawn;
    /** 这一帧排出来的挂着的提问(键号选项走它)。 */
    private Asking live;

    ChatCards() {
        var mc = Minecraft.getInstance();
        ui.setClipboard(() -> mc.keyboardHandler.getClipboard(), s -> mc.keyboardHandler.setClipboard(s));
        ui.setInputFactory(McTextInput.factory());
    }

    /** 换会话或重置:状态都不要了。 */
    void reset() {
        states.clear();
        stopTyping();
    }

    void beginFrame(Asking liveAsking) {
        hits.clear();
        fieldDrawn = false;
        live = liveAsking;
    }

    private static boolean pending(Source src) {
        return switch (src) {
            case Perm p -> p.card().waiting();
            case Ask a -> a.asking().open();
            case Done d -> false;
        };
    }

    private static Object key(Source src) {
        return switch (src) {
            case Perm p -> p.card();
            case Ask a -> a.asking();
            case Done d -> d.key();
        };
    }

    private State state(Source src) {
        return states.computeIfAbsent(key(src), k -> new State(pending(src)));
    }

    // ---- 文字 ----

    private static List<String> wrap(IDrawSurface s, String text, int w) {
        List<String> out = TextWrap.wrap(text, Math.max(8, w), s::textWidth, 0);
        return out.isEmpty() ? List.of("") : out;
    }

    /** 许可卡抬头的种类名:第一件事的动词。 */
    private static String kind(ConsentCards.Card card) {
        var lines = card.request().lines();
        return lines.isEmpty() ? "" : I18n.get(ModLanguageData.Keys.CARD_KIND_PREFIX + lines.get(0).kind().word());
    }

    private static String icon(ConsentCards.Card card) {
        var lines = card.request().lines();
        if (lines.isEmpty()) return "q";
        return switch (lines.get(0).kind().word()) {
            case "break" -> "brk";
            case "place" -> "cube";
            case "use_block" -> "chest";
            case "attack" -> "sword";
            case "use_entity" -> "paw";
            case "drop" -> "take";
            case "use_item" -> "axe";
            default -> "chat";
        };
    }

    /** 说明一行:涉及的东西与数量,再接她给的缘由。 */
    private static String sub(ConsentCards.Card card) {
        var lines = card.request().lines();
        if (lines.isEmpty()) return "";
        List<String> things = new ArrayList<>();
        for (var line : lines) {
            things.add(line.name().getString() + (line.count() > 1 ? " ×" + line.count() : ""));
        }
        String cause = lines.get(0).cause().getString();
        return String.join(", ", things) + (cause.isEmpty() ? "" : " - " + cause);
    }

    // ---- 高度 ----

    /** 这张卡此刻占多高(含上下各 2 的外距);折叠的过程中是正文与一行结果之间的插值。 */
    int height(IDrawSurface s, Source src, int w, long now) {
        State st = state(src);
        st.fold.to(pending(src) ? 1f : 0f, ClientPrefs.motion(Ease.T3), now);
        float f = st.fold.at(now);
        int body = f <= 0.001f ? 0 : bodyHeight(s, src, st, w - PAD_X * 2);
        return MARGIN * 2 + Math.round(body * f + SUM_H * (1f - f));
    }

    private int bodyHeight(IDrawSurface s, Source src, State st, int iw) {
        int h = PAD_T + TOP_ROW + TOP_GAP;
        switch (src) {
            case Perm p -> {
                h += wrap(s, ConsentMessage.summary(p.card()), iw).size() * LH;
                String sub = sub(p.card());
                if (!sub.isEmpty()) h += 1 + wrap(s, sub, iw).size() * LH;
                h += 7 + permButtonsH(s, iw);
            }
            case Ask a -> h += askHeight(s, a.asking(), iw);
            case Done d -> { }
        }
        return h + PAD_B;
    }

    private int askHeight(IDrawSurface s, Asking asking, int iw) {
        int h = 0;
        if (asking.reviewing()) {
            h += wrap(s, I18n.get(ModLanguageData.Keys.QUESTION_REVIEW), iw).size() * LH;
            h += 6 + asking.answers().size() * (LH + OPT_GAP) + 4 + BTN_H;
            return h;
        }
        Questions.Question q = asking.current();
        h += wrap(s, q.question(), iw).size() * LH;
        h += 6;
        int textW = iw - OPT_PAD_X * 2 - KEY - 6;
        for (Questions.Option o : q.options()) {
            int lines = 1 + (o.description() == null || o.description().isEmpty() ? 0 : wrap(s, o.description(), textW).size());
            h += OPT_PAD_Y * 2 + lines * LH + OPT_GAP;
        }
        h += OPT_PAD_Y * 2 + KEY;
        if (q.multiSelect()) h += 4 + BTN_H;
        return h;
    }

    // ---- 画 ----

    void draw(IDrawSurface s, Source src, int x, int y, int w, int mx, int my, long now, PanelPalette pal) {
        State st = state(src);
        int h = height(s, src, w, now);
        float f = st.fold.at(now);
        int cy = y + MARGIN, ch = h - MARGIN * 2;
        float hp = 1f / VectorTextures.unit();
        s.roundRect(x, cy, w, ch, CARD_R, PanelPalette.fade(pal.waiting(), 0.09f * f), PanelPalette.fade(pal.waiting(), 0.65f * f), hp * 2);
        s.pushScissor(x, cy, w, ch);
        boolean live = pending(src) && f > 0.98f;
        if (f > 0.01f) {
            int iw = w - PAD_X * 2;
            int bx = x + PAD_X, by = cy + PAD_T;
            switch (src) {
                case Perm p -> drawPerm(s, p.card(), st, bx, by, iw, mx, my, now, pal, f, live);
                case Ask a -> drawAsk(s, a.asking(), st, bx, by, iw, mx, my, now, pal, f, live);
                case Done d -> { }
            }
        }
        if (f < 0.99f) drawSummary(s, src, x + 5, cy + 2, w - 10, pal, 1f - f);
        s.popScissor();
    }

    private float hov(State st, String key, boolean on, long now) {
        Tween t = st.hover.computeIfAbsent(key, k -> new Tween(0f));
        t.to(on ? 1f : 0f, ClientPrefs.motion(Ease.T1), now);
        return t.at(now);
    }

    private void text(IDrawSurface s, String t, int x, int y, int argb) {
        if ((argb >>> 24) >= 8) s.drawText(t, x, y, argb, false);
    }

    /** 按钮:s2 底(悬停 s3)、主按钮强调色、拒绝红;高 18、半径 3。 */
    private void button(IDrawSurface s, State st, String id, String label, int x, int y, int w, int base, int hover,
                        int ink, boolean on, int mx, int my, long now, float alpha, Runnable run) {
        boolean hot = on && mx >= x && mx < x + w && my >= y && my < y + BTN_H;
        float hv = hov(st, id, hot, now);
        s.roundRect(x, y, w, BTN_H, 3f, PanelPalette.fade(NumenStyle.mixColor(base, hover, hv), alpha), 0, 0f);
        String clipped = com.dwinovo.numen.api.client.ui.TextClip.fit(s, label, w - 8);
        text(s, clipped, x + (w - s.textWidth(clipped)) / 2, y + (BTN_H - 8) / 2 + 1, PanelPalette.fade(ink, alpha));
        if (on && alpha > 0.9f) hits.add(new Hit(x, y, w, BTN_H, run));
    }

    private void drawTop(IDrawSurface s, String icon, String label, int bx, int by, PanelPalette pal, float a) {
        s.drawIcon(icon, bx, by + 0.5f, 10, PanelPalette.fade(pal.waiting(), a));
        text(s, label, bx + 14, by + 1, PanelPalette.fade(pal.waiting(), a));
    }

    private void drawPerm(IDrawSurface s, ConsentCards.Card card, State st, int bx, int by, int iw, int mx, int my, long now,
                          PanelPalette pal, float a, boolean live) {
        drawTop(s, icon(card), kind(card), bx, by, pal, a);
        int y = by + TOP_ROW + TOP_GAP;
        for (String line : wrap(s, ConsentMessage.summary(card), iw)) {
            text(s, "§l" + line, bx, y, PanelPalette.fade(pal.text(), a));
            y += LH;
        }
        String sub = sub(card);
        if (!sub.isEmpty()) {
            y += 1;
            for (String line : wrap(s, sub, iw)) {
                text(s, line, bx, y, PanelPalette.fade(pal.text2(), a));
                y += LH;
            }
        }
        y += 7;
        // 两排按钮叠在同一处:主排往左滑出去、淡掉,理由排从右边滑进来
        st.reason.to(st.reasoning ? 1f : 0f, ClientPrefs.motion(Ease.T3), now);
        float r = st.reason.at(now);
        float mainA = a * (1f - r), reasonA = a * r;
        int mainDx = Math.round(-14 * r);
        boolean mainOn = live && !st.reasoning;
        String[] labels = {I18n.get(ModLanguageData.Keys.CONSENT_DENY), I18n.get(ModLanguageData.Keys.CONSENT_ALLOW_REMEMBER),
                I18n.get(ModLanguageData.Keys.CONSENT_ALLOW)};
        int[][] rowsOfWidths = permButtonRows(s, iw);
        int which = 0, rowY = y;
        for (int[] row : rowsOfWidths) {
            int bx2 = bx + mainDx;
            for (int bw : row) {
                final int k = which++;
                boolean primary = k == 2;
                String id = k == 0 ? "deny" : k == 1 ? "always" : "allow";
                Runnable run = k == 0 ? () -> beginReason(st, card)
                        : k == 1 ? () -> card.answer(ConsentCards.ALLOW_REMEMBER, "") : () -> card.answer(ConsentCards.ALLOW_ONCE, "");
                button(s, st, id, labels[k], bx2, rowY, bw, primary ? pal.accent() : pal.s2(),
                        primary ? NumenStyle.mixColor(pal.accent(), 0xFFFFFFFF, 0.15f) : pal.s3(),
                        primary ? PanelPalette.ON_ACCENT : pal.text(), mainOn, mx, my, now, mainA, run);
                bx2 += bw + BTN_GAP;
            }
            rowY += BTN_H + BTN_GAP;
        }
        if (reasonA > 0.02f) {
            int rdx = Math.round(14 * (1f - r));
            boolean on = live && st.reasoning;
            // 返回、理由输入、红色"拒绝"
            boolean hot = on && mx >= bx + rdx && mx < bx + rdx + BTN_H && my >= y && my < y + BTN_H;
            float hv = hov(st, "back", hot, now);
            s.roundRect(bx + rdx, y, BTN_H, BTN_H, 3f, PanelPalette.fade(pal.s1(), hv * reasonA), 0, 0f);
            s.drawIcon("left", bx + rdx + 4, y + 4, 10, PanelPalette.fade(pal.text2(), reasonA));
            if (on) hits.add(new Hit(bx + rdx, y, BTN_H, BTN_H, () -> endReason(st)));
            String denyLabel = I18n.get(ModLanguageData.Keys.CONSENT_DENY);
            int dw = s.textWidth(denyLabel) + 18;
            int fx = bx + rdx + BTN_H + BTN_GAP, fw = iw - BTN_H - BTN_GAP - dw - BTN_GAP;
            inputBox(s, st, fx, y, fw, pal, reasonA, now, I18n.get(ModLanguageData.Keys.CARD_WHY_NOT));
            button(s, st, "deny2", denyLabel, bx + rdx + iw - dw, y, dw, pal.err(), NumenStyle.mixColor(pal.err(), 0xFFFFFFFF, 0.15f), 0xFFFFFFFF, on,
                    mx, my, now, reasonA, () -> card.answer(ConsentCards.DENY, typed()));
        }
    }

    /**
     * 三颗按钮怎么排(原型的 {@code .btn{flex:1}} 加不换行字):每颗不会窄过自己的字加两边 9 的内边距,有富余就均分、
     * 字长的先按字长定下、余下的再均分;一行放不下就换到下一行,不截字。
     */
    private int[][] permButtonRows(IDrawSurface s, int iw) {
        String[] labels = {I18n.get(ModLanguageData.Keys.CONSENT_DENY), I18n.get(ModLanguageData.Keys.CONSENT_ALLOW_REMEMBER),
                I18n.get(ModLanguageData.Keys.CONSENT_ALLOW)};
        int[] min = new int[3];
        for (int i = 0; i < 3; i++) min[i] = s.textWidth(labels[i]) + 18;
        List<int[]> rows = new java.util.ArrayList<>();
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

    private int permButtonsH(IDrawSurface s, int iw) {
        int rows = permButtonRows(s, iw).length;
        return rows * BTN_H + (rows - 1) * BTN_GAP;
    }

    /** 输入框:s2 底、半径 4、聚焦时描一圈强调色;真输入框摆在里面。 */
    private void inputBox(IDrawSurface s, State st, int x, int y, int w, PanelPalette pal, float alpha, long now, String placeholder) {
        float hp = 1f / VectorTextures.unit();
        boolean focus = typingOwner == st && field != null && field.isFocused();
        s.roundRect(x, y, w, BTN_H, 4f, PanelPalette.fade(pal.s2(), alpha),
                focus ? PanelPalette.fade(pal.accent(), alpha) : 0, hp * 2);
        if (typingOwner == st && field != null) {
            field.placeholder(placeholder);
            field.setBounds(x + 8, y, Math.max(8, w - 16), BTN_H);
            ui.render(s, HostThemeColors.current(), -1, -1, now);
            fieldDrawn = true;
            hits.add(new Hit(x, y, w, BTN_H, () -> { }));
        }
    }

    private void drawAsk(IDrawSurface s, Asking asking, State st, int bx, int by, int iw, int mx, int my, long now,
                         PanelPalette pal, float a, boolean live) {
        int total = asking.questions().size();
        String top = I18n.get(ModLanguageData.Keys.CARD_QUESTION) + (total > 1 ? " " + Math.min(asking.step() + 1, total) + "/" + total : "");
        drawTop(s, "q", top, bx, by, pal, a);
        int y = by + TOP_ROW + TOP_GAP;
        if (asking.reviewing()) {
            for (String line : wrap(s, I18n.get(ModLanguageData.Keys.QUESTION_REVIEW), iw)) {
                text(s, "§l" + line, bx, y, PanelPalette.fade(pal.text(), a));
                y += LH;
            }
            y += 6;
            for (Questions.Answer ans : asking.answers()) {
                String line = com.dwinovo.numen.api.client.ui.TextClip.fit(s, ans.question() + " · " + ans.answer(), iw);
                text(s, line, bx, y, PanelPalette.fade(pal.text2(), a));
                y += LH + OPT_GAP;
            }
            y += 4;
            button(s, st, "submit", I18n.get(ModLanguageData.Keys.QUESTION_SUBMIT), bx, y, iw, pal.accent(),
                    NumenStyle.mixColor(pal.accent(), 0xFFFFFFFF, 0.15f), PanelPalette.ON_ACCENT, live, mx, my, now, a, asking::submit);
            return;
        }
        Questions.Question q = asking.current();
        for (String line : wrap(s, q.question(), iw)) {
            text(s, "§l" + line, bx, y, PanelPalette.fade(pal.text(), a));
            y += LH;
        }
        y += 6;
        float hp = 1f / VectorTextures.unit();
        int textW = iw - OPT_PAD_X * 2 - KEY - 6;
        int index = 0;
        for (Questions.Option o : q.options()) {
            boolean desc = o.description() != null && !o.description().isEmpty();
            List<String> dlines = desc ? wrap(s, o.description(), textW) : List.of();
            int oh = OPT_PAD_Y * 2 + (1 + dlines.size()) * LH;
            boolean picked = asking.picked(asking.step(), index);
            boolean hot = live && mx >= bx && mx < bx + iw && my >= y && my < y + oh;
            float hv = hov(st, "opt" + index, hot, now);
            int base = picked ? PanelPalette.fade(pal.accent(), 0.16f) : NumenStyle.mixColor(pal.s2(), pal.s3(), hv);
            s.roundRect(bx, y, iw, oh, 4f, PanelPalette.fade(base, a), picked ? PanelPalette.fade(pal.accent(), a) : 0, hp * 2);
            keyBox(s, bx + OPT_PAD_X, y + OPT_PAD_Y, index + 1, picked, pal, a);
            int tx = bx + OPT_PAD_X + KEY + 6;
            text(s, "§l" + com.dwinovo.numen.api.client.ui.TextClip.fit(s, o.label(), textW), tx, y + OPT_PAD_Y + 1, PanelPalette.fade(pal.text(), a));
            int ly = y + OPT_PAD_Y + LH + 1;
            for (String dl : dlines) {
                text(s, dl, tx, ly, PanelPalette.fade(pal.text2(), a));
                ly += LH;
            }
            final int pick = index;
            if (live) hits.add(new Hit(bx, y, iw, oh, () -> pickOption(asking, pick)));
            y += oh + OPT_GAP;
            index++;
        }
        // "其他…":点开是输入框与发送
        int oh = OPT_PAD_Y * 2 + KEY;
        boolean typing = st.other;
        st.reason.to(typing ? 1f : 0f, ClientPrefs.motion(Ease.T3), now);
        float tr = st.reason.at(now);
        boolean hot = live && !typing && mx >= bx && mx < bx + iw && my >= y && my < y + oh;
        float hv = hov(st, "other", hot, now);
        s.roundRect(bx, y, iw, oh, 4f, PanelPalette.fade(NumenStyle.mixColor(pal.s2(), pal.s3(), hv), a), 0, 0f);
        keyBox(s, bx + OPT_PAD_X, y + OPT_PAD_Y, index + 1, false, pal, a);
        int tx = bx + OPT_PAD_X + KEY + 6;
        if (tr < 0.98f) {
            text(s, "§l" + I18n.get(ModLanguageData.Keys.CARD_OTHER), tx + Math.round(-10 * tr), y + OPT_PAD_Y + 1,
                    PanelPalette.fade(pal.text(), a * (1f - tr)));
        }
        if (typing && tr > 0.02f) {
            int sendW = BTN_H + 6;
            int fy = y + (oh - BTN_H) / 2;
            int fx = tx + Math.round(10 * (1f - tr)), fw = bx + iw - OPT_PAD_X - sendW - BTN_GAP - fx;
            inputBox(s, st, fx, fy, fw, pal, a * tr, now, I18n.get(ModLanguageData.Keys.CARD_TELL_HER));
            boolean on = live;
            boolean sh = on && mx >= bx + iw - OPT_PAD_X - sendW && mx < bx + iw - OPT_PAD_X && my >= fy && my < fy + BTN_H;
            float shv = hov(st, "send", sh, now);
            int sx = bx + iw - OPT_PAD_X - sendW;
            s.roundRect(sx, fy, sendW, BTN_H, 3f, PanelPalette.fade(NumenStyle.mixColor(pal.accent(), 0xFFFFFFFF, 0.15f * shv), a * tr), 0, 0f);
            s.drawIcon("up", sx + (sendW - 10) / 2f, fy + 4, 10, PanelPalette.fade(PanelPalette.ON_ACCENT, a * tr));
            if (on) hits.add(new Hit(sx, fy, sendW, BTN_H, () -> submitOther(asking)));
        } else if (live) {
            hits.add(new Hit(bx, y, iw, oh, () -> beginOther(st, asking)));
        }
        y += oh;
        if (q.multiSelect()) {
            y += 4;
            button(s, st, "next", I18n.get(ModLanguageData.Keys.QUESTION_NEXT), bx, y, iw, pal.accent(),
                    NumenStyle.mixColor(pal.accent(), 0xFFFFFFFF, 0.15f), PanelPalette.ON_ACCENT, live, mx, my, now, a, asking::next);
        }
    }

    private void keyBox(IDrawSurface s, int x, int y, int n, boolean picked, PanelPalette pal, float a) {
        s.roundRect(x, y, KEY, KEY, 3f, PanelPalette.fade(picked ? pal.accent() : pal.s1(), a), 0, 0f);
        String t = String.valueOf(n);
        text(s, t, x + (KEY - s.textWidth(t)) / 2 + 1, y + 2, PanelPalette.fade(picked ? PanelPalette.ON_ACCENT : pal.text2(), a));
    }

    /** 收成一行:图标、结果、淡色的补充(原型的 .cd)。 */
    private void drawSummary(IDrawSurface s, Source src, int x, int y, int w, PanelPalette pal, float a) {
        String icon;
        int tone;
        String main;
        String extra = "";
        switch (src) {
            case Perm p -> {
                ConsentCards.Card c = p.card();
                if (c.chosen() == ConsentCards.DENY) {
                    icon = "x";
                    tone = pal.err();
                    main = I18n.get(ModLanguageData.Keys.CARD_DENIED);
                    extra = c.note().isEmpty() ? "" : "\"" + c.note() + "\"";
                } else if (c.chosen() >= 0) {
                    icon = "check";
                    tone = pal.ok();
                    main = I18n.get(c.chosen() == ConsentCards.ALLOW_REMEMBER ? ModLanguageData.Keys.CARD_ALLOWED_ALWAYS
                            : ModLanguageData.Keys.CARD_ALLOWED_ONCE);
                    extra = kind(c);
                } else {
                    icon = "right";
                    tone = pal.text2();
                    main = ConsentMessage.result(c);
                }
            }
            case Ask ask -> {
                icon = "right";
                tone = pal.ok();
                var answers = ask.asking().answers();
                main = answers.isEmpty() ? "" : answers.get(answers.size() - 1).answer();
            }
            case Done d -> {
                icon = "right";
                tone = pal.ok();
                main = d.text();
            }
        }
        s.drawIcon(icon, x, y + 2, 10, PanelPalette.fade(tone, a));
        int tx = x + 15;
        String shown = com.dwinovo.numen.api.client.ui.TextClip.fit(s, main, w - 15);
        text(s, shown, tx, y + 3, PanelPalette.fade(pal.text2(), a));
        if (!extra.isEmpty()) {
            int ex = tx + s.textWidth(shown) + 5;
            if (x + w - ex > 12) {
                text(s, com.dwinovo.numen.api.client.ui.TextClip.fit(s, extra, x + w - ex), ex, y + 3, PanelPalette.fade(pal.text3(), a));
            }
        }
    }

    // ---- 动作 ----

    private void beginReason(State st, ConsentCards.Card card) {
        st.reasoning = true;
        startTyping(st, text -> card.answer(ConsentCards.DENY, text));
    }

    private void endReason(State st) {
        st.reasoning = false;
        stopTyping();
    }

    private void beginOther(State st, Asking asking) {
        st.other = true;
        startTyping(st, text -> {
            if (!text.isBlank()) asking.other(text);
        });
    }

    private void pickOption(Asking asking, int i) {
        stopTyping();
        asking.pick(i);
    }

    private void submitOther(Asking asking) {
        String text = typed();
        if (!text.isBlank()) {
            stopTyping();
            asking.other(text);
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
    }

    private void stopTyping() {
        if (typingOwner != null) {
            typingOwner.reasoning = false;
            typingOwner.other = false;
        }
        typingOwner = null;
        typingSubmit = null;
        field = null;
        ui.clear();
    }

    private String typed() {
        return field == null || field.value() == null ? "" : field.value().trim();
    }

    /** 有个卡片输入框在接字。 */
    boolean typing() {
        return typingOwner != null && field != null;
    }

    boolean charTyped(char ch) {
        return typing() && ui.charTyped(ch);
    }

    /**
     * 键:在写时 Esc 退出输入、回车交出去;不在写时挂着提问的数字键选选项(第 n+1 个是"其他")、Esc 是现在不想答、
     * 左键回上一题(数字与左键只在输入行空着时)。返回是否吃掉了。
     */
    boolean keyPressed(int keyCode, int modifiers, boolean composerEmpty) {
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
        Asking asking = live;
        if (asking == null || !asking.open()) return false;
        if (keyCode == KeyCodes.ESCAPE) {
            asking.decline();
            return true;
        }
        if (!composerEmpty) return false;   // 输入行里已有字:数字与方向键是字与光标
        if (keyCode == KeyCodes.LEFT) {
            asking.back();
            return true;
        }
        int digit = KeyCodes.digit(keyCode);
        if (digit > 0) {
            if (asking.reviewing()) {
                if (digit == 1) asking.submit();
                return true;
            }
            int options = asking.current().options().size();
            if (digit <= options) {
                asking.pick(digit - 1);
                return true;
            }
            if (digit == options + 1) {
                State st = states.get(asking);
                if (st != null) beginOther(st, asking);
                return true;
            }
        }
        return false;
    }

    /** 点击:落在这一帧画出来的按钮、选项、输入框上返回 true(输入框里的点击交给真输入框)。 */
    boolean click(double mx, double my, int button) {
        if (button != 0) return false;
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (h.has(mx, my)) {
                if (typing() && fieldDrawn && field.contains(mx, my)) {
                    return ui.mouseClicked(mx, my, button);
                }
                h.run().run();
                return true;
            }
        }
        return false;
    }
}
