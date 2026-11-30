package com.dwinovo.numen.api.client.ui;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** 框只有一种画法:一笔圆角矩形,底色加一圈发丝线。 */
class NumenStyleTest {

    private static final class Recorder implements IDrawSurface {
        final List<float[]> rounds = new ArrayList<>();
        final List<int[]> inks = new ArrayList<>();

        @Override public void fillGradient(int x, int y, int w, int h, int topArgb, int bottomArgb) {}
        @Override public void pushPose() {}
        @Override public void translate(float dx, float dy) {}
        @Override public void scale(float k) {}
        @Override public void popPose() {}
        @Override public void pushAlpha(float factor) {}
        @Override public void popAlpha() {}
        @Override public float hairline() { return 0.25f; }
        @Override public void fillRect(int x, int y, int w, int h, int argb) {}
        @Override public void drawText(String text, int x, int y, int argb, boolean shadow) {}
        @Override public int textWidth(String text) { return 0; }
        @Override public int lineHeight() { return 9; }
        @Override public void pushScissor(int x, int y, int w, int h) {}
        @Override public void popScissor() {}
        @Override public void roundRect(float x, float y, float w, float h, float tl, float tr, float br, float bl, int fillArgb, int strokeArgb, float strokeWidth) {
            rounds.add(new float[]{x, y, w, h, tl, tr, br, bl, strokeWidth});
            inks.add(new int[]{fillArgb, strokeArgb});
        }
        @Override public void drawIcon(String icon, float x, float y, float size, int argb, float degrees) { }
        @Override public void drawHead(com.dwinovo.numen.api.client.ui.HeadSkin skin, float x, float y, float size, com.dwinovo.numen.api.client.ui.HeadPose pose, int argb) { }
    }

    @Test
    void aBoxIsOneRoundedRectWithAHairlineRing() {
        Recorder s = new Recorder();
        NumenStyle.box(s, 10, 20, 100, 18, 0xFF111111, 0xFFEEEEEE);

        assertEquals(1, s.rounds.size(), "底与描边是同一笔,没有别的形状");
        float r = NumenStyle.R_CONTROL;
        assertArrayEquals(new float[]{10, 20, 100, 18, r, r, r, r, 0.25f}, s.rounds.get(0), "控件那一档的圆角,描边是画布的发丝线宽");
        assertArrayEquals(new int[]{0xFF111111, 0xFFEEEEEE}, s.inks.get(0));
    }
}
