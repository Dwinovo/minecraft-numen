package com.dwinovo.numen.api.client.ui.svg;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RingRasterTest {

    private static int alpha(int[] px, int side, int x, int y) {
        return px[y * side + x] >>> 24;
    }

    @Test
    void aFullRingIsSolidBetweenItsRadiiAndEmptyInsideAndAround() {
        int inner = 8, outer = 20;
        int side = RingRaster.side(outer);
        int[] px = RingRaster.bake(inner, outer, 360f);
        assertEquals(side * side, px.length);
        int c = side / 2;
        assertEquals(0, alpha(px, side, c, c), "the hole");
        assertEquals(255, alpha(px, side, c + 14, c), "the band, to the right");
        assertEquals(255, alpha(px, side, c, c - 14), "the band, above");
        assertEquals(0, alpha(px, side, 0, 0), "outside the circle");
        assertEquals(0, alpha(px, side, c, 0), "the margin stays empty so a turned sample reads nothing");
    }

    @Test
    void aSolidDiscHasNoHole() {
        int outer = 10;
        int side = RingRaster.side(outer);
        int[] px = RingRaster.bake(0, outer, 360f);
        assertEquals(255, alpha(px, side, side / 2, side / 2));
    }

    @Test
    void aSectorStartsAtTheRightAndOpensClockwise() {
        int inner = 8, outer = 20;
        int side = RingRaster.side(outer);
        int[] px = RingRaster.bake(inner, outer, 90f);
        int c = side / 2;
        assertEquals(255, alpha(px, side, c + 10, c + 10), "between right and down");
        assertEquals(0, alpha(px, side, c + 10, c - 11), "between right and up");
        assertEquals(0, alpha(px, side, c - 11, c + 10), "between down and left");
        assertEquals(0, alpha(px, side, c + 3, c + 3), "inside the inner radius");
    }

    @Test
    void theEdgeOfTheCurveIsAntiAliased() {
        int outer = 20;
        int side = RingRaster.side(outer);
        int[] px = RingRaster.bake(0, outer, 360f);
        boolean soft = false;
        for (int x = 0; x < side && !soft; x++) {
            int a = alpha(px, side, x, RingRaster.PAD + 2);
            soft = a > 0 && a < 255;
        }
        assertTrue(soft);
    }

    @Test
    void radiiAndSweepThatMakeNoShapeAreRefused() {
        assertThrows(IllegalArgumentException.class, () -> RingRaster.bake(0, 0, 360f));
        assertThrows(IllegalArgumentException.class, () -> RingRaster.bake(5, 5, 360f));
        assertThrows(IllegalArgumentException.class, () -> RingRaster.bake(0, 5, 0f));
    }
}
