package com.dwinovo.numen.api.client.ui.part;

import com.dwinovo.numen.api.client.ui.Ease;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.Tween;
import com.dwinovo.numen.api.client.ui.frame.Frame;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 快捷输入的胶囊,照原型的 {@code .qi}:一条面板色的圆角框,最左边是这句话说给谁的头像,往右是输入与右边那一格
 * (那两样是 {@link Composer} 的,摆法见 {@link #LOOK})。换一个人说(Tab)时旧头像缩小着往上淡掉、新头像从下面弹上来。
 */
public final class QuickPill {

    public static final int W = 214;
    public static final int H = 20;
    private static final int PAD = 3, FACE = 14, GAP = 6;
    private static final float RADIUS = 4f;

    /** 胶囊里那条输入的摆法:框是胶囊的,字从头像右边起,按钮离右边与头像离左边一样远。 */
    public static final Composer.Look LOOK = new Composer.Look(false, PAD + FACE + GAP, PAD);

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
    /**
     * @param x,y   胶囊的左上角(宽 {@link #W}、高 {@link #H})
     * @param input 画输入与右边那一格(胶囊与头像画完之后)
     */
    public void render(Frame f, Model m, int x, int y, Runnable input) {
        PanelPalette pal = f.pal();
        f.surface().roundRect(x, y, W, H, RADIUS, pal.panel(), PageKit.outline(pal), f.hairline());
        drawFaces(f, m, x + PAD, y + (H - FACE) / 2);
        input.run();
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
