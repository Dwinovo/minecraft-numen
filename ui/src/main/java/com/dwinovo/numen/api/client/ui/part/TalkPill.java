package com.dwinovo.numen.api.client.ui.part;

import com.dwinovo.numen.api.client.ui.Ease;
import com.dwinovo.numen.api.client.ui.FadeLayers;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.NumenStyle;
import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.TextClip;
import com.dwinovo.numen.api.client.ui.Tween;
import com.dwinovo.numen.api.client.ui.frame.Frame;

/**
 * 按住说话的胶囊,照原型的 {@code .pt}:从左到右是一颗状态(在听是呼吸的红点)、这句话说给谁的头像、一排跟着音量跳的竖条、
 * 听出来的字、说了多久。松开以后竖条收起,红点换成转圈(在把话认出来),认完发出去换成绿勾。
 *
 * <p>一个零件对象是一次按下:竖条的高度是它记着的。
 */
public final class TalkPill {

    /** 这一次说话走到哪了。 */
    public enum Stage {
        /** 按着,在听。 */
        LISTENING,
        /** 松开了,在把话认出来。 */
        WORKING,
        /** 发出去了。 */
        SENT
    }

    /**
     * @param key       这句话说给谁:头的动作按它记
     * @param level     此刻的音量 0..1(只在听的时候用)
     * @param heard     听出来的字;还没有是空串
     * @param elapsedMs 说了多久
     */
    public record Model(String key, Avatar.Model avatar, Stage stage, float level, String heard, long elapsedMs) {}

    public static final int H = 22;
    private static final int PAD_LEFT = 4, PAD_RIGHT = 9, GAP = 6, FACE = 14;
    private static final float RADIUS = 4f;
    /** 状态那一格:红点的直径,换成图标(转圈、勾)以后的宽。 */
    private static final float DOT = 6f, MARK = 10f;
    private static final int BREATH_MS = 1100;
    /** 竖条:几根、每根多宽、隔多远、最矮与最高比最矮多出多少、多久换一次高度。 */
    private static final int BARS = 16;
    private static final float BAR_W = 1.5f, BAR_GAP = 1.5f, BAR_MIN = 2f, BAR_SWING = 11f;
    private static final float BARS_W = 46f;
    private static final int BAR_STEP_MS = 90;
    private static final int HEARD_MAX = 150;

    /** 红点、转圈、勾轮流在场。 */
    private final FadeLayers marks = new FadeLayers(0.4f, 0f);
    /** 状态那一格的宽;竖条那一排露出多少(0..1)与它的不透明度。 */
    private final Tween markWidth = new Tween(DOT);
    private final Tween barsWidth = new Tween(1f);
    private final Tween barsOpacity = new Tween(1f);
    /** 每根竖条上一拍与这一拍的高度(0..1),两拍之间直线走过去。 */
    private final float[] from = new float[BARS];
    private final float[] to = new float[BARS];
    private long beat = Long.MIN_VALUE;

    /**
     * @param cx     胶囊水平居中在哪
     * @param bottom 胶囊的底边
     */
    public void render(Frame f, Model m, float cx, int bottom) {
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        long now = f.now();
        boolean listening = m.stage() == Stage.LISTENING;
        markWidth.to(listening ? DOT : MARK, f.ms(Ease.T3), now);
        barsWidth.to(listening ? 1f : 0f, f.ms(Ease.T3), now);
        barsOpacity.to(listening ? 1f : 0f, f.ms(Ease.T2), now);
        float markW = markWidth.at(now), barsK = barsWidth.at(now), barsA = barsOpacity.at(now);
        String heard = TextClip.fit(s, m.heard(), HEARD_MAX);
        String time = clock(m.elapsedMs());
        // 字多到被裁短时这一格就是上限那么宽(原型的 max-width),不随裁在哪个字上忽宽忽窄
        int heardW = heard.equals(m.heard()) ? s.textWidth(heard) : HEARD_MAX;
        int timeW = s.textWidth(time);
        float w = PAD_LEFT + markW + GAP + FACE + GAP + BARS_W * barsK + GAP + (heardW > 0 ? heardW + GAP : 0) + timeW + PAD_RIGHT;
        int y = bottom - H;
        float x = cx - w / 2f;
        s.roundRect(x, y, w, H, RADIUS, pal.panel(), PageKit.outline(pal), f.hairline());

        float at = x + PAD_LEFT;
        drawMark(f, m.stage(), at, y, markW);
        at += markW + GAP;
        Avatar.plain(f, m.avatar(), "talk:" + m.key(), Math.round(at), y + (H - FACE) / 2, FACE);
        at += FACE + GAP;
        step(m.level(), listening, now, f.reducedMotion());
        if (barsA > 0.01f) drawBars(f, at, y, BARS_W * barsK, barsA, now);
        at += BARS_W * barsK + GAP;
        int ty = NumenStyle.textTop(y, H);
        if (heardW > 0) {
            f.text(heard, Math.round(at), ty, pal.text());
            at += heardW + GAP;
        }
        f.text(time, Math.round(at), ty, pal.text3());
    }

    private void drawMark(Frame f, Stage stage, float x, int y, float w) {
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        float cx = x + w / 2f, cy = y + H / 2f;
        for (FadeLayers.View v : marks.update(stage.name(), f.now(), f.reducedMotion())) {
            switch (Stage.valueOf(v.name())) {
                case LISTENING -> {
                    float d = DOT * v.scale();
                    s.roundRect(cx - d / 2f, cy - d / 2f, d, d, d / 2f,
                            PanelPalette.fade(pal.err(), v.opacity() * Ease.breathe(f.now(), BREATH_MS)), 0, 0f);
                }
                case WORKING -> {
                    float d = MARK * v.scale();
                    f.icon("spinner", cx - d / 2f, cy - d / 2f, d, PanelPalette.fade(pal.text2(), v.opacity()), Ease.spin(f.now()));
                }
                case SENT -> {
                    float d = MARK * v.scale();
                    f.icon("check", cx - d / 2f, cy - d / 2f, d, PanelPalette.fade(pal.ok(), v.opacity()), 0f);
                }
            }
        }
    }

    /** 到了新的一拍就给每根竖条定下一个高度:音量乘上一段各根错开的起伏与一点各不相同的抖动;不在听就都落回最矮。 */
    private void step(float level, boolean listening, long now, boolean reduced) {
        long b = Math.floorDiv(now, (long) BAR_STEP_MS);
        if (b == beat) return;
        beat = b;
        float loud = listening ? Math.max(0f, Math.min(1f, level)) : 0f;
        for (int k = 0; k < BARS; k++) {
            float wave = 0.4f + 0.6f * (float) Math.sin(b * (BAR_STEP_MS / 180.0) + k);
            float next = Math.max(0f, loud * wave * jitter(b, k));
            from[k] = reduced ? next : to[k];
            to[k] = next;
        }
    }

    /** 第 {@code beat} 拍第 {@code k} 根的抖动 0..1:由拍数与根数算出来,同一拍重画不变。 */
    private static float jitter(long beat, int k) {
        long h = beat * 0x9E3779B97F4A7C15L + k * 0xC2B2AE3D27D4EB4FL;
        h ^= h >>> 29;
        h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 32;
        return (h & 0xFFFF) / 65535f;
    }

    private void drawBars(Frame f, float x, int y, float w, float alpha, long now) {
        IDrawSurface s = f.surface();
        float t = (now - beat * BAR_STEP_MS) / (float) BAR_STEP_MS;
        int ink = PanelPalette.fade(f.pal().text(), alpha);
        for (int k = 0; k < BARS; k++) {
            float bx = k * (BAR_W + BAR_GAP);
            // 露在这一排的宽度里的才画(原型的 overflow:hidden):最后一根本来就被裁掉半个单位,收起的途中从右边一根根没掉
            float bw = Math.min(BAR_W, w - bx);
            if (bw <= 0f) break;
            float h = BAR_MIN + BAR_SWING * (from[k] + (to[k] - from[k]) * t);
            s.roundRect(x + bx, y + (H - h) / 2f, bw, h, bw / 2f, ink, 0, 0f);
        }
    }

    private static String clock(long elapsedMs) {
        long seconds = Math.max(0L, elapsedMs) / 1000;
        return seconds / 60 + ":" + (seconds % 60 < 10 ? "0" : "") + seconds % 60;
    }
}
