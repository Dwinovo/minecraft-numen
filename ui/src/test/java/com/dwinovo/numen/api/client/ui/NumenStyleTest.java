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
        @Override public void ring(float cx, float cy, float inner, float outer, float startDeg, float sweepDeg, int argb) { }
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

    @Test
    void aMiddleRowDrawsItsLineAndGroundBetweenTheFramesSides() {
        Recorder s = new Recorder();
        NumenStyle.groupRow(s, 10, 20, 100, 24, RowPlace.MIDDLE, 0x0FFFFFFF, 0x2BFFFFFF);

        assertEquals(2, s.rounds.size());
        // 线:左右各让开框的一道发丝线
        assertArrayEquals(new float[]{10.25f, 20, 99.5f, 0.25f, 0, 0, 0, 0, 0}, s.rounds.get(0));
        // 底:从线下面起,到下一行的线为止,四个角都是直的
        assertArrayEquals(new float[]{10.25f, 20.25f, 99.5f, 23.75f, 0, 0, 0, 0, 0}, s.rounds.get(1));
    }

    @Test
    void theOnlyRowOfAGroupHasNoLineAndFollowsTheFramesCorners() {
        Recorder s = new Recorder();
        NumenStyle.groupRow(s, 10, 20, 100, 24, RowPlace.ONLY, 0x0FFFFFFF, 0x2BFFFFFF);

        assertEquals(1, s.rounds.size(), "the frame's own lines are its top and bottom");
        float r = NumenStyle.R_CONTROL - 0.25f;
        assertArrayEquals(new float[]{10.25f, 20.25f, 99.5f, 23.5f, r, r, r, r, 0}, s.rounds.get(0), "inside the frame on all four sides");
    }

    @Test
    void aRowWithNoGroundDrawsOnlyItsLine() {
        Recorder s = new Recorder();
        NumenStyle.groupRow(s, 10, 20, 100, 24, RowPlace.LAST, 0, 0x2BFFFFFF);
        assertEquals(1, s.rounds.size());
        NumenStyle.groupRow(s, 10, 20, 100, 24, RowPlace.FIRST, 0, 0x2BFFFFFF);
        assertEquals(1, s.rounds.size(), "the first row has neither");
    }

    @Test
    void aLineOfTextSitsInTheMiddleOfItsBox() {
        // 墨迹 8 行:偶数高的框里上下一样多,奇数高的框里下面多一行(与别的东西居中时同一种取整)
        for (int h : new int[]{15, 18, 20, 22, 24, 28}) {
            int top = NumenStyle.textTop(100, h) - 100, bottom = h - top - NumenStyle.TEXT_INK;
            assertEquals(h % 2, bottom - top, "h=" + h + " top=" + top + " bottom=" + bottom);
            assertEquals(NumenStyle.centerIn(100, h, 8), NumenStyle.textTop(100, h), "an 8-high icon in the same row sits level with the text");
        }
    }

    @Test
    void aBlockOfLinesIsCentredAsOnePiece() {
        // 两行、行距 11:墨迹从第一行的顶到第二行的底共 19
        assertEquals(100 + 5, NumenStyle.textTop(100, 30, 2, 11), "30 - 19 = 11: five above, six below");
        assertEquals(NumenStyle.textTop(100, 24), NumenStyle.textTop(100, 24, 1, 11), "one line is the single-line rule");
    }
}
