package com.dwinovo.numen.api.client.ui.svg;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 形的边归到物理像素上:共用的边归整以后还是共用的,方的还是方的。 */
class PixelGridTest {

    private static PixelGrid at(float unit) {
        PixelGrid g = new PixelGrid();
        g.pose(unit, unit, 0, 0, true, unit);
        return g;
    }

    @Test
    void anEdgeGoesToTheNearestPixelBoundaryAndAHalfGoesBack() {
        assertEquals(227, PixelGrid.edge(227.25));
        assertEquals(228, PixelGrid.edge(227.75));
        assertEquals(4, PixelGrid.edge(4.5), "exactly between two boundaries: the earlier one");
        assertEquals(4, PixelGrid.edge(4.5004), "and so does a value that is a rounding error away from it");
        assertEquals(4, PixelGrid.edge(4.4996));
    }

    @Test
    void aHairlineIsOnePixelWhereverItFalls() {
        for (float unit : new float[]{2.25f, 2.5f, 2.75f}) {
            PixelGrid g = at(unit);
            float hp = 1f / unit;
            for (int x = 0; x < 40; x++) {
                assertTrue(g.rect(x, 3, hp, 20));
                assertEquals(1, g.widthPx(), unit + " at " + x);
            }
        }
    }

    @Test
    void edgesThatSitOneHairlineInsideAFrameStayOnePixelInside() {
        // 组框与框里一行的线:线左右各让开一道发丝线
        for (float unit : new float[]{2.25f, 2.5f, 2.75f}) {
            PixelGrid g = at(unit);
            float hp = 1f / unit;
            for (int x = 0; x < 40; x++) {
                g.rect(x, 0, 101, 30);
                float left = g.left(), right = g.right();
                g.rect(x + hp, 7, 101 - 2 * hp, hp);
                assertEquals(left + hp, g.left(), 1e-4, unit + " at " + x);
                assertEquals(right - hp, g.right(), 1e-4, unit + " at " + x);
            }
        }
    }

    @Test
    void aSharedEdgeStaysShared() {
        // 分段钮最后一格的右缘就是外框的右缘,哪怕一个是加出来的、一个是直接给的
        PixelGrid g = at(2.25f);
        float hp = 1f / 2.25f, x = 13, w = 110, pitch = (w - hp) / 3;
        g.rect(x, 0, w, 15);
        float frameRight = g.right();
        float left = x + 2 * pitch;
        g.rect(left, 0, x + 3 * pitch + hp - left, 15);
        assertEquals(frameRight, g.right(), 1e-4);
    }

    @Test
    void aSquareStaysSquareAndKeepsItsCentre() {
        // 开关的钮:9 个单位见方,2.25 倍下是 20.25 个像素
        PixelGrid g = at(2.25f);
        for (int x = 0; x < 20; x++) {
            for (int y = 0; y < 20; y++) {
                assertTrue(g.rect(x + 1.5f, y + 1.5f, 9, 9));
                assertEquals(20, g.widthPx());
                assertEquals(20, g.heightPx());
                double cx = (x + 1.5 + 4.5) * 2.25, mid = (g.left() + g.right()) / 2.0 * 2.25;
                assertTrue(Math.abs(cx - mid) <= 0.5 + PixelGrid.TIE, "centre moved by " + (mid - cx));
            }
        }
    }

    @Test
    void anIconTakesTheSizeItWasBakedAt() {
        // 10 个单位的图标,2.25 倍下烘成 23 像素:画出来就是 23 像素见方
        PixelGrid g = at(2.25f);
        assertEquals(23, PixelGrid.span(10 * 2.25));
        g.square(100, 50, 10, 23);
        assertEquals(23, g.widthPx());
        assertEquals(23, g.heightPx());
        assertEquals(23 / 2.25, g.right() - g.left(), 1e-4);
    }

    @Test
    void theOriginOfThePoseCounts() {
        // 整块挪了半个像素:归到的边界跟着变
        PixelGrid g = new PixelGrid();
        g.pose(2.25, 2.25, 0.6, 0, true, 2.25f);
        g.rect(1, 0, 10, 5);
        assertEquals((3 - 0.6) / 2.25, g.left(), 1e-4, "2.25 + 0.6 = 2.85 goes to 3");
    }

    @Test
    void aTurnedOrScaledPoseIsLeftAlone() {
        PixelGrid g = new PixelGrid();
        g.pose(2.25, 2.25, 0, 0, false, 2.25f);
        assertFalse(g.aligned(), "rotated");
        g.pose(2.16, 2.16, 0, 0, true, 2.25f);
        assertFalse(g.aligned(), "in the middle of a scale animation");
        g.pose(2.25, 2.25, 17.3, 4, true, 2.25f);
        assertTrue(g.aligned());
    }

    @Test
    void aSliverThatCoversNoPixelCentreIsNotDrawn() {
        PixelGrid g = at(2.25f);
        assertFalse(g.rect(10.1f, 10, 0.1f, 8), "22.7 to 22.95: both edges go to 23");
        assertFalse(g.rect(10, 10, 0.1f, 0.1f), "a square a quarter of a pixel wide");
    }
}
