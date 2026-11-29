package com.dwinovo.numen.api.client.ui.part;

import com.dwinovo.numen.api.client.ui.Ease;
import com.dwinovo.numen.api.client.ui.HeadMotion;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.NumenStyle;
import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.Tween;
import com.dwinovo.numen.api.client.ui.frame.Frame;

import java.util.List;

/**
 * 一个会话的头像:她是一颗立体的头(悬停时朝指针转,忙碌时缩成自转的小方块),群是两张叠着的脸;
 * 等你时外面一圈呼吸的框,有新话、出了错时右上角一颗点,不在线的头发灰。
 */
public final class Avatar {

    private Avatar() {}

    /**
     * 一张脸:屏幕层给的句柄。零件只说画在哪、多大、此刻忙不忙、朝哪看;脸从哪张皮肤来、有没有别的模组接管它的样子,
     * 是给句柄的那一边的事。
     */
    public interface Face {
        /**
         * 立体的头。{@code place} 是"哪一处的哪一位":同一处同一位每帧用同一个键,这颗头的动作才接得上。
         *
         * @param look 朝哪看;null = 正面
         * @param tint 整颗头的着色与不透明度
         */
        void head(IDrawSurface s, String place, boolean busy, HeadMotion.Look look, long nowMs, float x, float y, float size,
                  int tint);

        /** 平面的脸(群里叠着的那两张)。 */
        void flat(IDrawSurface s, int x, int y, int size);
    }

    /** 右上角那颗点。 */
    public enum Dot { NONE, NEW, ERROR }

    /**
     * @param faces   一张 = 她;群是它的成员(只画前两张,一张也没有就什么都不画)
     * @param group   是不是群
     * @param online  她在不在线(不在线的头发灰,也不朝指针转)
     * @param busy    她在想或在干活
     * @param waiting 她在等主人答复
     */
    public record Model(List<Face> faces, boolean group, boolean online, boolean busy, boolean waiting, Dot dot) {}

    /** 不在线的头的着色:发灰、变淡。 */
    public static final int OFFLINE_TINT = 0x6BC0C0C0;

    /** 指针相对这颗头的方向;给 {@link #draw} 让头朝它转。 */
    public static HeadMotion.Look lookAt(Frame f, int x, int y, int size) {
        return HeadMotion.lookAt(f.mouseX() - (x + size / 2f), f.mouseY() - (y + size / 2f), size);
    }

    /**
     * 带状态的头像。{@code key} 是"哪一处的哪一位",这一处的过渡(发灰、圈、点)与头的动作都按它记。
     *
     * @param look 朝哪看;null = 正面
     */
    public static void draw(Frame f, Model m, String key, int x, int y, int size, HeadMotion.Look look) {
        if (m.group()) {
            group(f, m, x, y, size);
            return;
        }
        IDrawSurface s = f.surface();
        PanelPalette pal = f.pal();
        // 离线的头发灰变淡走 480(.av>img 的 filter 与 opacity),等你的圈走 320,小点弹簧放大走 480
        float off = f.anim(key + ":off", m.online() ? 0f : 1f, Ease.T3, Tween.Curve.SHEET);
        int tint = NumenStyle.mixColor(0xFFFFFFFF, OFFLINE_TINT, off);
        float ringA = f.anim(key + ":ring", m.waiting() ? 1f : 0f, Ease.T2, Tween.Curve.SHEET);
        if (ringA > 0.01f) {
            float ring = size * 1.4f;
            s.roundRect(x + size / 2f - ring / 2f, y + size / 2f - ring / 2f, ring, ring, ring * 0.2f, 0,
                    PanelPalette.fade(pal.waiting(), breathe(f.now()) * ringA), Math.max(1f, ring * 0.06f));
        }
        m.faces().get(0).head(s, key, m.busy(), m.online() ? look : null, f.now(), x, y, size, tint);
        float dotS = f.anim(key + ":dot", m.dot() != Dot.NONE ? 1f : 0f, Ease.T3, Tween.Curve.SPRING);
        if (dotS > 0.01f) {
            float d = 6f * dotS;
            float cx = x + size - size * 0.14f - 3f - 2 + 3f, cy = y - size * 0.14f + 1 + 3f;
            int dotColor = m.dot() == Dot.ERROR ? pal.err() : pal.accent();
            s.roundRect(cx - d / 2f - 1.3f * dotS, cy - d / 2f - 1.3f * dotS, d + 2.6f * dotS, d + 2.6f * dotS,
                    (d + 2.6f * dotS) / 2f, pal.solid(), 0, 0f);
            s.roundRect(cx - d / 2f, cy - d / 2f, d, d, d / 2f, dotColor, 0, 0f);
        }
    }

    /** 不带圈与点的头像(名字胶囊里那颗):忙碌照样缩成小方块,不在线发灰,不朝指针转。 */
    public static void plain(Frame f, Model m, String key, int x, int y, int size) {
        if (m.group()) {
            group(f, m, x, y, size);
            return;
        }
        m.faces().get(0).head(f.surface(), key, m.busy(), null, f.now(), x, y, size, m.online() ? 0xFFFFFFFF : OFFLINE_TINT);
    }

    private static void group(Frame f, Model m, int x, int y, int size) {
        List<Face> faces = m.faces();
        if (faces.isEmpty()) return;
        IDrawSurface s = f.surface();
        int small = Math.round(size * 0.72f);
        faces.get(0).flat(s, x, y, small);
        if (faces.size() > 1) {
            int bx = x + size - small, by = y + size - small;
            s.roundRect(bx - 1.2f, by - 1.2f, small + 2.4f, small + 2.4f, 2f, f.pal().solid(), 0, 0f);
            faces.get(1).flat(s, bx, by, small);
        }
    }

    /**
     * 原型的 {@code @keyframes breathe}:一圈 1.8 秒,前半程从 1 缓入缓出到 0.35,后半程回到 1(每一半是 ease-in-out)。
     */
    private static float breathe(long now) {
        float p = (now % 1800L) / 1800f;
        float seg = Ease.inOut(p < 0.5f ? p * 2f : (p - 0.5f) * 2f);
        return p < 0.5f ? 1f - 0.65f * seg : 0.35f + 0.65f * seg;
    }
}
