package com.dwinovo.numen.api.client.ui.svg;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SvgRasterTest {

    private static final String PLUS = "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 12 12\" fill=\"none\" "
            + "stroke=\"currentColor\" stroke-width=\"1.3\" stroke-linecap=\"round\" stroke-linejoin=\"round\">"
            + "<path d=\"M6 2.5v7M2.5 6h7\"/></svg>";

    private static int alpha(int[] px, int size, int x, int y) {
        return px[y * size + x] >>> 24;
    }

    @Test
    void strokedIconCoversItsLinesAndLeavesTheCornersEmpty() {
        int[] px = SvgRaster.rasterize(SvgIcon.parse(PLUS), 24);
        assertEquals(255, alpha(px, 24, 12, 12), "the crossing is solid");
        assertEquals(255, alpha(px, 24, 12, 8), "the upright bar is solid");
        assertEquals(0, alpha(px, 24, 1, 1), "the corner is empty");
        assertEquals(0xFFFFFF, px[12 * 24 + 12] & 0xFFFFFF, "pixels are white, only alpha varies");
    }

    @Test
    void sameIconScalesWithThePhysicalSize() {
        SvgIcon icon = SvgIcon.parse(PLUS);
        int small = covered(SvgRaster.rasterize(icon, 12));
        int large = covered(SvgRaster.rasterize(icon, 48));
        assertTrue(large > small * 10, "four times the size covers about sixteen times the pixels");
    }

    private static int covered(int[] px) {
        int n = 0;
        for (int p : px) if ((p >>> 24) > 0) n++;
        return n;
    }

    @Test
    void filledEvenOddPathLeavesAHole() {
        String ring = "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 40 40\" fill=\"currentColor\">"
                + "<path fill-rule=\"evenodd\" d=\"M5 5H35V35H5ZM15 15H25V25H15Z\"/></svg>";
        int[] px = SvgRaster.rasterize(SvgIcon.parse(ring), 40);
        assertEquals(255, alpha(px, 40, 8, 8));
        assertEquals(0, alpha(px, 40, 20, 20), "the inner square is a hole");
    }

    @Test
    void groupTransformMovesAndScalesTheStroke() {
        String gear = "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 12 12\" fill=\"none\" stroke=\"currentColor\" "
                + "stroke-width=\"1\"><g transform=\"translate(2 2) scale(.5)\" stroke-width=\"4\">"
                + "<path d=\"M0 8H16\"/></g></svg>";
        SvgIcon icon = SvgIcon.parse(gear);
        assertEquals(1, icon.pieces().size());
        assertEquals(2f, icon.pieces().get(0).strokeWidth(), 1e-5);
        int[] px = SvgRaster.rasterize(icon, 12);
        assertEquals(255, alpha(px, 12, 6, 6), "y = 2 + 8 * .5 = 6");
    }

    @Test
    void polygonOpacityAndClipPathAreHonoured() {
        String svg = "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 20 20\" fill=\"currentColor\">"
                + "<defs><clipPath id=\"c\"><rect width=\"10\" height=\"20\"/></clipPath></defs>"
                + "<g clip-path=\"url(#c)\"><polygon points=\"0,0 20,0 20,20 0,20\"/></g>"
                + "<rect x=\"12\" y=\"0\" width=\"8\" height=\"8\" fill-opacity=\".5\"/></svg>";
        int[] px = SvgRaster.rasterize(SvgIcon.parse(svg), 20);
        assertEquals(255, alpha(px, 20, 5, 10), "inside the clip");
        assertEquals(0, alpha(px, 20, 15, 15), "outside the clip nothing is drawn");
        int half = alpha(px, 20, 16, 4);
        assertTrue(half > 120 && half < 135, "half transparent, got " + half);
    }

    @Test
    void unsupportedElementsAndTransformsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> SvgIcon.parse(
                "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 12 12\"><text>x</text></svg>"));
        assertThrows(IllegalArgumentException.class, () -> SvgIcon.parse(
                "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 12 12\"><g transform=\"rotate(10)\"/></svg>"));
        assertThrows(IllegalArgumentException.class, () -> SvgIcon.parse("<svg viewBox=\"1 1 12 12\"/>"));
    }
}
