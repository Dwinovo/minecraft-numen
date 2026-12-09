package com.dwinovo.numen.api.client.ui.part;

import com.dwinovo.numen.api.client.ui.Ease;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.NumenStyle;
import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.Tween;
import com.dwinovo.numen.api.client.ui.frame.Frame;

import java.util.EnumSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 快捷输入的胶囊,照原型的 {@code .qi}:一条面板色的圆角框,最左边是这句话说给谁的头像,往右是输入与右边那一格
 * (那两样是 {@link Composer} 的,摆法见 {@link #LOOK})。换一个人说(Tab)时旧头像缩小着往上淡掉、新头像从下面弹上来;
 * 话发出去以后胶囊收拢成只剩头像的一小块,那句话与发送键往上淡掉,过一会儿({@link #spent})就该收起了。
 */
public final class QuickPill {

    public static final int W = 214;
    public static final int H = 20;
    private static final int PAD = 3, FACE = 14, GAP = 6, ACT_SIDE = 16;
    private static final float RADIUS = 4f;

    /** 胶囊里那条输入的摆法:框是胶囊的,字从头像右边起,按钮离右边与头像离左边一样远。 */
    public static final Composer.Look LOOK = new Composer.Look(false, PAD + FACE + GAP, PAD);

    /** 发出去以后收拢成的宽:只剩头像那一格。 */
    private static final int SENT_W = PAD + FACE + PAD;
    /** 收拢到这么宽以后字与按钮不再跟着往左挤:头像、输入两边的空、按钮都排不下了,往右溢出去。 */
    private static final int CONTENT_MIN_W = PAD + FACE + GAP + GAP + ACT_SIDE + PAD;
    /** 发出去的那句话与发送键往上走多远。 */
    private static final float SENT_RISE = 6f;
    /** 发出去以后多久该收起。 */
    private static final int SPENT_MS = 380;
    /** 换人时头像缩到多小、离原位多远(退场往上、进场从下)。 */
    private static final float FACE_AWAY_SCALE = 0.5f, FACE_AWAY_DY = 4f;

    /**
     * @param key 这句话说给谁:换了就是换人,头像按它认
     */
    public record Model(String key, Avatar.Model avatar) {}

    /** 一位的头像此刻的样子;退场的那位留到淡完。 */
    private static final class Face {
        Avatar.Model avatar;
        final Tween opacity = new Tween(1f);
        final Tween scale = new Tween(1f);
        final Tween dy = new Tween(0f);
    }

    private final Map<String, Face> faces = new LinkedHashMap<>();
    private final Tween width = new Tween(W);
    private final Tween content = new Tween(1f);
    private final Tween rise = new Tween(0f);
    /** 发出去以后那句话与发送键由它画(输入那一边已经清空了)。 */
    private final Composer sentComposer = new Composer(LOOK);
    private String sentText;
    private long sentAt = -1;

    /** 这句话发出去了:胶囊开始收拢,带着这句话淡掉。 */
    public void send(String text) {
        sentText = text;
    }

    /** 发出去的那一下演得差不多了:该收起了。 */
    public boolean spent(Frame f) {
        return sentAt >= 0 && f.now() >= sentAt + f.ms(SPENT_MS);
    }

    /**
     * @param x,y   胶囊没收拢时的左上角(宽 {@link #W}、高 {@link #H})
     * @param input 画输入与右边那一格(胶囊与头像画完之后);话发出去以后不再调
     */
    public void render(Frame f, Model m, int x, int y, Runnable input) {
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        long now = f.now();
        boolean sent = sentText != null;
        if (sent && sentAt < 0) sentAt = now;
        width.to(sent ? SENT_W : W, f.ms(Ease.T3), now);
        float w = width.at(now);
        // 胶囊始终居中:收拢是两边往中间收,里面的东西跟着左边走
        s.pushPose();
        s.translate((W - w) / 2f, 0f);
        s.roundRect(x, y, w, H, RADIUS, pal.panel(), PageKit.outline(pal), f.hairline());
        drawFaces(f, m, x + PAD, y + (H - FACE) / 2);
        if (sent) drawLeaving(f, x, y, w);
        else input.run();
        s.popPose();
    }

    /** 发出去的那句话与发送键:往上淡掉。 */
    private void drawLeaving(Frame f, int x, int y, float w) {
        IDrawSurface s = f.surface();
        long now = f.now();
        content.to(0f, f.ms(Ease.T2), now, Tween.Curve.CSS);
        rise.to(1f, f.ms(Ease.T3), now);
        float a = content.at(now);
        if (a <= 0.01f) return;
        int cw = Math.max(CONTENT_MIN_W, Math.round(w));
        s.pushAlpha(a);
        s.pushPose();
        s.translate(0f, -SENT_RISE * rise.at(now));
        sentComposer.render(f, new Composer.Model(false, Composer.Act.SEND, EnumSet.of(Composer.Act.SEND), null, null), x, y, cw, H,
                () -> drawSent(f, x, y, cw), () -> { });
        s.popPose();
        s.popAlpha();
    }

    /** 发出去的那句话,摆在输入原来的地方:长过那一格的露出末尾(刚打完时光标就在那儿)。 */
    private void drawSent(Frame f, int x, int y, int w) {
        IDrawSurface s = f.surface();
        int tx = LOOK.textX(x), room = LOOK.textW(w);
        if (room <= 0) return;
        f.pushClip(tx, y, room, H);
        f.text(sentText, tx + Math.min(0, room - s.textWidth(sentText)), NumenStyle.textTop(y, H), f.pal().text());
        f.popClip();
    }

    private void drawFaces(Frame f, Model m, int x, int y) {
        IDrawSurface s = f.surface();
        long now = f.now();
        Face current = faces.get(m.key());
        if (current == null) {
            current = new Face();
            if (!faces.isEmpty()) {
                // 换人:新头像不淡入,从下面半大的地方弹回原位
                current.scale.snap(FACE_AWAY_SCALE);
                current.dy.snap(FACE_AWAY_DY);
            }
            faces.put(m.key(), current);
        }
        current.avatar = m.avatar();
        for (Iterator<Map.Entry<String, Face>> it = faces.entrySet().iterator(); it.hasNext();) {
            Map.Entry<String, Face> e = it.next();
            Face face = e.getValue();
            boolean here = face == current;
            face.opacity.to(here ? 1f : 0f, f.ms(Ease.T2), now, Tween.Curve.CSS);
            face.scale.to(here ? 1f : FACE_AWAY_SCALE, f.ms(Ease.T3), now, Tween.Curve.SPRING);
            face.dy.to(here ? 0f : -FACE_AWAY_DY, f.ms(Ease.T3), now, Tween.Curve.SPRING);
            float a = face.opacity.at(now);
            if (!here && a <= 0.01f) {
                it.remove();
                continue;
            }
            float k = face.scale.at(now);
            s.pushAlpha(a);
            s.pushPose();
            // 原型的 scale(k) translateY(dy):先挪再缩,挪的那一截也跟着缩
            s.translate(x + FACE / 2f, y + FACE / 2f);
            s.scale(k);
            s.translate(-FACE / 2f, face.dy.at(now) - FACE / 2f);
            Avatar.plain(f, face.avatar, "quick:" + e.getKey(), 0, 0, FACE);
            s.popPose();
            s.popAlpha();
        }
    }
}
