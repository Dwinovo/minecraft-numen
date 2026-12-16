package com.dwinovo.numen.api.client.ui.part;

import com.dwinovo.numen.api.client.ui.Ease;
import com.dwinovo.numen.api.client.ui.FadeLayers;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.NumenStyle;
import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.TextClip;
import com.dwinovo.numen.api.client.ui.TextSwap;
import com.dwinovo.numen.api.client.ui.Tween;
import com.dwinovo.numen.api.client.ui.frame.Frame;

import java.util.Set;

/**
 * 聊天页底下那一行输入,照原型的 {@code .cfield}:一个圆角框,左边是字,右边一格是此刻能做的那一件事——有字是强调色的发送、
 * 空着是麦克风、录音中麦克风变红、她在忙是停止。聚焦时描边换成强调色。那一格左边可以有一截最淡的提示(这句话发出去谁会回);
 * 框窄到放不下它与字时不画。
 *
 * <p>真输入框(接字、接输入法)是拼页那一边的控件:这里画它的框,用 {@link Look#textX}、{@link Look#textW} 说它该摆在哪,
 * 在画框与画右边那一格之间回调它画自己。
 *
 * <p>框长什么样、字与那一格离两边多远由 {@link Look} 说:聊天页里是 {@link #FIELD};嵌在别的零件里(快捷输入的胶囊)时
 * 框是那个零件的,这里只摆字与右边那一格。
 */
public final class Composer {

    private static final int ACT_SIDE = 16;
    private static final float RADIUS = 4f;
    /** 提示:字两边各留 6,最宽 126;框不到 230 宽就不画(字的地方不够了)。 */
    private static final int NOTE_PAD = 6, NOTE_MAX_W = 126, NOTE_MIN_FIELD = 230;

    /**
     * 一条输入的摆法。
     *
     * @param framed    画不画自己的框(底色与描边)
     * @param padLeft   文字离左边多远
     * @param padRight  右边那一格里的按钮离右边多远
     * @param leftActW  左边那一格(附件)的宽;没有这一格是 0
     */
    public record Look(boolean framed, int padLeft, int padRight, int leftActW) {

        public Look(boolean framed, int padLeft, int padRight) {
            this(framed, padLeft, padRight, 0);
        }

        /** 右边那一格的宽:按钮贴着格子左边,右边留 {@link #padRight}。 */
        public int actW() {
            return ACT_SIDE + padRight;
        }

        /** 文字区(真输入框)的左缘与宽。 */
        public int textX(int x) {
            return x + padLeft + leftActW;
        }

        public int textW(int w) {
            return w - padLeft - leftActW - actW();
        }

        /** 右边那一格的左缘。 */
        public int actX(int x, int w) {
            return x + w - actW();
        }

        /** 左边那一格的左缘。 */
        public int leftActX(int x) {
            return x + padLeft;
        }
    }

    /** 聊天页底下那一条,照原型的 {@code .cfield}:自己画框,字离左边 9,按钮离右边 2。 */
    public static final Look FIELD = new Look(true, 9, 2);

    /**
     * 聊天页里能附图的那一条:左边多一格附件按钮。12 的图标离框边 4(和这一行上下的留白一样),
     * 字紧跟着那一格;字形自己左边带着一点空,所以那一格比图标两边各 4 窄一点,看上去图标离框边与离字一样远。
     */
    public static final Look FIELD_ATTACH = new Look(true, 1, 2, 18);

    /** 右边那一格此刻是什么。 */
    public enum Act { SEND, MIC, RECORDING, STOP }

    /**
     * @param act     右边那一格这一帧是什么
     * @param enabled 此刻按得动的那几样(换状态的那一小会儿上一样还在退场,它也按自己按不按得动来画)
     * @param actTip  指着那一格时的提示;没有 = null
     * @param note    那一格左边的一截提示;没有 = null
     */
    public record Model(boolean focused, Act act, Set<Act> enabled, String actTip, String note) {}

    /** 发送、麦克风、停止轮流在场:进场淡入并带弹簧放大(从 0.4 起),退场反着走(原型的 .cbtn>*)。 */
    private final FadeLayers actLayers = new FadeLayers(0.4f, 0f);
    /** 提示换字:旧的淡出、新的淡入。 */
    private final TextSwap noteSwap = new TextSwap("");

    private final Look look;

    public Composer(Look look) {
        this.look = look;
    }

    /** 提示在宽 {@code w} 的框里占多宽({@code inkW} 是它的字宽);没有提示、框太窄是 0。真输入框的宽要让出这一截。 */
    public static int noteW(int inkW, int w) {
        return inkW <= 0 || w < NOTE_MIN_FIELD ? 0 : Math.min(NOTE_MAX_W, inkW + NOTE_PAD * 2);
    }

    /**
     * @param y    字与右边那一格那一行的顶边({@code h} 是这一行的高)
     * @param grow 框从那一行往上多包住多高(附件条摆在里面);字与右边那一格仍在底下那一行
     * @param input 画真输入框(框画完之后、右边那一格之前)
     * @param onAct 点了右边那一格(只在它按得动时)
     */
    public void render(Frame f, Model m, int x, int y, int w, int h, float grow, Runnable input, Runnable onAct) {
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        if (look.framed()) {
            // 原型的 .cfield:聚焦的描边(强调色 70%、两倍粗)与平时的发丝线之间走 320 毫秒
            float fo = f.anim("composer:focus", m.focused() ? 1f : 0f, Ease.T2, Tween.Curve.SHEET);
            s.roundRect(x, y - grow, w, h + grow, RADIUS, pal.s1(),
                    NumenStyle.mixColor(pal.hair(), PanelPalette.fade(pal.accent(), 0.7f), fo), f.hairline() * (1f + fo));
        }
        input.run();

        int ax = look.actX(x, w);
        int actW = look.actW();
        String note = noteSwap.text(m.note() == null ? "" : m.note(), f.now(), f.reducedMotion());
        int room = noteW(s.textWidth(note), w);
        if (room > 0) {
            String shown = TextClip.fit(s, note, room - NOTE_PAD * 2);
            f.text(shown, ax - NOTE_PAD - s.textWidth(shown), NumenStyle.textTop(y, h), PanelPalette.fade(pal.text3(), noteSwap.alpha(f.now())));
        }
        float hover = f.hover("composer:act", f.over(ax, y, actW, h));
        for (FadeLayers.View v : actLayers.update(m.act().name(), f.now(), f.reducedMotion())) {
            Act a = Act.valueOf(v.name());
            drawAct(f, a, m.enabled().contains(a), v.opacity(), v.scale(), a == m.act() ? hover : 0f, ax, y, h);
        }
        boolean on = m.enabled().contains(m.act());
        // 按不动时也吞掉点击,不落到后面
        f.hit(ax, y, actW, h, on ? onAct : () -> { }, on ? m.actTip() : null);
    }

    /** 16 的按钮:按得动的发送是强调色圆角底、白色向上的箭头;别的是淡色的图标,录音中是红的。 */
    private static void drawAct(Frame f, Act a, boolean on, float opacity, float scale, float hover, int ax, int y, int h) {
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        boolean send = a == Act.SEND && on;
        String icon = switch (a) {
            case SEND -> "up";
            case MIC, RECORDING -> "mic";
            case STOP -> "stop";
        };
        int ink = send ? PanelPalette.ON_ACCENT
                : a == Act.RECORDING ? pal.err()
                : NumenStyle.mixColor(pal.text2(), pal.text(), on ? hover : 0f);
        float side = ACT_SIDE * scale;
        float bx = ax + (ACT_SIDE - side) / 2f, by = y + (h - side) / 2f;
        if (send) s.roundRect(bx, by, side, side, 3f, PanelPalette.fade(pal.accent(), opacity), 0, 0f);
        else if (hover > 0f && on) s.roundRect(bx, by, side, side, 3f, PanelPalette.fade(pal.s2(), opacity * hover), 0, 0f);
        float icon10 = 10f * scale;
        s.drawIcon(icon, bx + (side - icon10) / 2f, by + (side - icon10) / 2f, icon10,
                PanelPalette.fade(ink, opacity * (on ? 1f : 0.5f)));
    }
}
