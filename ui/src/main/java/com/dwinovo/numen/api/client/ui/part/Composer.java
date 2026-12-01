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
 * <p>真输入框(接字、接输入法)是拼页那一边的控件:这里画它的框,用 {@link #textX}、{@link #textW} 说它该摆在哪,
 * 在画框与画右边那一格之间回调它画自己。
 */
public final class Composer {

    /** 文字离框左边多远;右边那一格里的按钮边长,与它右边到框边的空。照原型。 */
    private static final int PAD_LEFT = 9;
    private static final int ACT_SIDE = 16;
    private static final int ACT_PAD_R = 2;
    /** 右边那一格的宽:按钮贴着格子左边,右边留 {@link #ACT_PAD_R}。 */
    public static final int ACT_W = ACT_SIDE + ACT_PAD_R;
    private static final float RADIUS = 4f;
    /** 提示:字两边各留 6,最宽 126;框不到 230 宽就不画(字的地方不够了)。 */
    private static final int NOTE_PAD = 6, NOTE_MAX_W = 126, NOTE_MIN_FIELD = 230;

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

    /** 文字区(真输入框)在框里的左缘与宽。 */
    public static int textX(int x) {
        return x + PAD_LEFT;
    }

    public static int textW(int w) {
        return w - PAD_LEFT - ACT_W;
    }

    /** 提示在宽 {@code w} 的框里占多宽({@code inkW} 是它的字宽);没有提示、框太窄是 0。真输入框的宽要让出这一截。 */
    public static int noteW(int inkW, int w) {
        return inkW <= 0 || w < NOTE_MIN_FIELD ? 0 : Math.min(NOTE_MAX_W, inkW + NOTE_PAD * 2);
    }

    /** 右边那一格的左缘。 */
    public static int actX(int x, int w) {
        return x + w - ACT_W;
    }

    /**
     * @param input 画真输入框(框画完之后、右边那一格之前)
     * @param onAct 点了右边那一格(只在它按得动时)
     */
    public void render(Frame f, Model m, int x, int y, int w, int h, Runnable input, Runnable onAct) {
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        // 原型的 .cfield:聚焦的描边(强调色 70%、两倍粗)与平时的发丝线之间走 320 毫秒
        float fo = f.anim("composer:focus", m.focused() ? 1f : 0f, Ease.T2, Tween.Curve.SHEET);
        s.roundRect(x, y, w, h, RADIUS, pal.s1(), NumenStyle.mixColor(pal.hair(), PanelPalette.fade(pal.accent(), 0.7f), fo),
                f.hairline() * (1f + fo));
        input.run();

        int ax = actX(x, w);
        String note = noteSwap.text(m.note() == null ? "" : m.note(), f.now(), f.reducedMotion());
        int room = noteW(s.textWidth(note), w);
        if (room > 0) {
            String shown = TextClip.fit(s, note, room - NOTE_PAD * 2);
            f.text(shown, ax - NOTE_PAD - s.textWidth(shown), NumenStyle.textTop(y, h), PanelPalette.fade(pal.text3(), noteSwap.alpha(f.now())));
        }
        float hover = f.hover("composer:act", f.over(ax, y, ACT_W, h));
        for (FadeLayers.View v : actLayers.update(m.act().name(), f.now(), f.reducedMotion())) {
            Act a = Act.valueOf(v.name());
            drawAct(f, a, m.enabled().contains(a), v.opacity(), v.scale(), a == m.act() ? hover : 0f, ax, y, h);
        }
        boolean on = m.enabled().contains(m.act());
        // 按不动时也吞掉点击,不落到后面
        f.hit(ax, y, ACT_W, h, on ? onAct : () -> { }, on ? m.actTip() : null);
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
