package com.dwinovo.numen.api.client.ui.svg;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RoundRectRasterTest {

    private static int alpha(int[] px, int side, int x, int y) {
        return px[y * side + x] >>> 24;
    }

    @Test
    void fillIsSolidInTheMiddleAndRoundedAtTheCorners() {
        int r = 6;
        int side = RoundRectRaster.side(r);
        int[] px = RoundRectRaster.bake(r, 0);
        assertEquals(side * side, px.length);
        int mid = side / 2;
        assertEquals(255, alpha(px, side, mid, mid));
        assertEquals(255, alpha(px, side, mid, RoundRectRaster.PAD), "the straight edge reaches the rim");
        assertEquals(0, alpha(px, side, RoundRectRaster.PAD, RoundRectRaster.PAD), "the corner pixel is cut away");
        int soft = alpha(px, side, RoundRectRaster.PAD + 1, RoundRectRaster.PAD + 1);
        assertTrue(soft > 0 && soft < 255, "the curve is anti-aliased, got " + soft);
    }

    @Test
    void padCopiesTheEdgeSoLinearSamplingNeverReadsTheNeighbour() {
        int r = 4;
        int side = RoundRectRaster.side(r);
        int[] px = RoundRectRaster.bake(r, 0);
        int mid = side / 2;
        assertEquals(alpha(px, side, mid, RoundRectRaster.PAD), alpha(px, side, mid, 0));
        assertEquals(alpha(px, side, RoundRectRaster.PAD, mid), alpha(px, side, 0, mid));
        assertEquals(alpha(px, side, side - 1 - RoundRectRaster.PAD, mid), alpha(px, side, side - 1, mid));
    }

    @Test
    void ringHasAnEdgeAndAnEmptyInside() {
        int r = 6;
        int side = RoundRectRaster.side(r);
        int[] px = RoundRectRaster.bake(r, 1);
        int mid = side / 2;
        assertEquals(255, alpha(px, side, mid, RoundRectRaster.PAD), "the top edge is the stroke");
        assertEquals(0, alpha(px, side, mid, mid), "the inside is empty");
        assertEquals(0, alpha(px, side, mid, RoundRectRaster.PAD + 1), "a one pixel stroke is one pixel");
    }

    @Test
    void cutoutIsTheFillTurnedInsideOut() {
        int r = 6;
        int side = RoundRectRaster.side(r);
        int[] fill = RoundRectRaster.bake(r, 0), cut = RoundRectRaster.bakeCutout(r);
        for (int i = 0; i < fill.length; i++) {
            assertEquals(255, (fill[i] >>> 24) + (cut[i] >>> 24), "coverage and its complement add up");
            assertEquals(0xFFFFFF, cut[i] & 0xFFFFFF);
        }
        assertEquals(255, alpha(cut, side, RoundRectRaster.PAD, RoundRectRaster.PAD), "outside the corner is solid");
        assertEquals(0, alpha(cut, side, side / 2, side / 2), "inside is empty");
    }

    @Test
    void everyPixelIsWhite() {
        for (int p : RoundRectRaster.bake(5, 0)) {
            if ((p >>> 24) != 0) assertEquals(0xFFFFFF, p & 0xFFFFFF);
        }
    }

    /** 界面里用到的半径(1 到 16 个单位)在界面缩放 2.25、2.5、2.75 下换成的物理半径,每一张都要对。 */
    @Test
    void everyRadiusTheUiUsesBakesCleanly() {
        for (float scale : new float[] {2.25f, 2.5f, 2.75f}) {
            for (int units = 1; units <= 16; units++) {
                int r = (int) Math.ceil(units * scale - 1e-4);
                for (int stroke : new int[] {0, 1, 2}) {
                    int side = RoundRectRaster.side(r);
                    int[] px = RoundRectRaster.bake(r, stroke);
                    String at = "radius " + units + " units at " + scale + " (" + r + " px), stroke " + stroke;
                    assertEquals(side * side, px.length, at);
                    for (int y = 0; y < side; y++) {
                        for (int x = 0; x < side; x++) {
                            int p = px[y * side + x];
                            assertEquals(0xFFFFFF, p & 0xFFFFFF, at + ": every texel is white, so filtering never darkens the edge");
                            assertEquals(alpha(px, side, x, y), alpha(px, side, side - 1 - x, y), at + ": symmetric left to right");
                            assertEquals(alpha(px, side, x, y), alpha(px, side, x, side - 1 - y), at + ": symmetric top to bottom");
                        }
                    }
                    if (r >= 3) {
                        assertTrue(alpha(px, side, RoundRectRaster.PAD, RoundRectRaster.PAD) < 40, at + ": corner cut away");
                    }
                    int mid = side / 2;
                    assertEquals(255, alpha(px, side, mid, RoundRectRaster.PAD), at + ": top edge reaches the rim");
                    assertEquals(stroke == 0 ? 255 : 0, alpha(px, side, mid, mid), at + ": middle");
                }
            }
        }
    }

    private static int[] corners(float w, float h, float r) {
        int[] out = new int[4];
        RoundRectRaster.cornerPixels(w, h, r, r, r, r, out);
        return out;
    }

    @Test
    void aRadiusThatFitsIsRoundedUpToWholePixels() {
        assertArrayEquals(new int[]{9, 9, 9, 9}, corners(200f, 54f, 9f), "4 units at 2.25 pixels a unit");
        assertArrayEquals(new int[]{11, 11, 11, 11}, corners(200f, 54f, 10.2f));
    }

    @Test
    void twoCornersOfAPillNeverAddUpToMoreThanItsHeight() {
        // 开关的轨:22×12 个单位、半径 6。按 2.25、2.5、2.75 倍,半径的像素数都不是整的
        for (float unit : new float[]{2.25f, 2.5f, 2.75f}) {
            int[] r = corners(22 * unit, 12 * unit, 6 * unit);
            assertTrue(r[0] + r[3] <= 12 * unit, unit + ": left edge " + r[0] + "+" + r[3]);
            assertTrue(r[1] + r[2] <= 12 * unit, unit + ": right edge");
            assertEquals(r[0], r[3], unit + ": the two ends of one edge stay the same size");
            assertEquals(r[0], r[1]);
            assertTrue(12 * unit - 2 * r[0] < 2, unit + ": no more than the rounding is given up");
        }
    }

    @Test
    void aCircleFitsOnAllFourEdges() {
        // 开关的钮:9 个单位见方、半径 4.5,2.25 倍下是 20.25 像素
        int[] r = corners(20.25f, 20.25f, 10.125f);
        assertArrayEquals(new int[]{10, 10, 10, 10}, r);
    }

    @Test
    void unequalCornersGiveUpTheLargerOne() {
        // 气泡:上面两个大角、下面两个小角,高刚好放下一大一小的小数半径;取整以后多出来的那个像素从大的角上收
        int[] out = new int[4];
        RoundRectRaster.cornerPixels(100f, 12.5f, 9.5f, 9.5f, 3f, 3f, out);
        assertArrayEquals(new int[]{9, 9, 3, 3}, out);
    }
}
