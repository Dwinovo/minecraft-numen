package com.dwinovo.numen.api.client.ui;

/**
 * 画一颗带动作的立方体头:忙碌时脚下一团影子,再按 {@link HeadMotion} 此刻的姿态画立方体。
 * 列表行、名字胶囊、资料面板的大头像都经这里,影子的位置与浓淡只此一份。
 */
public final class HeadPainter {

    private HeadPainter() {}

    /** 影子:左右各缩进头宽的 30%,贴着头的下沿,高是头高的 8%。 */
    private static final float SHADOW_INSET = 0.30f;
    private static final float SHADOW_H = 0.08f;
    private static final float SHADOW_BOTTOM = 0.02f;
    private static final int SHADOW_ARGB = 0x80000000;

    public static void draw(IDrawSurface s, HeadSkin skin, HeadMotion motion, float x, float y, float size,
                            int argb) {
        float shadow = motion.shadow();
        if (shadow > 0.01f) {
            float h = size * SHADOW_H;
            int a = Math.round((SHADOW_ARGB >>> 24) * shadow * ((argb >>> 24) / 255f));
            s.roundRect(x + size * SHADOW_INSET, y + size * (1f - SHADOW_BOTTOM) - h, size * (1f - 2 * SHADOW_INSET), h,
                    h / 2f, a << 24, 0, 0f);
        }
        s.drawHead(skin, x, y, size, motion.pose(), argb);
    }
}
