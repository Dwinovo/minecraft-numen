package com.dwinovo.numen.api.client.ui.svg;

import org.junit.jupiter.api.Test;

import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SvgPathTest {

    @Test
    void relativeAndAbsoluteLinesMeetAtTheSamePoints() {
        Rectangle2D b = SvgPath.parse("M6 2.5v7M2.5 6h7").getBounds2D();
        assertEquals(2.5, b.getMinX(), 1e-6);
        assertEquals(9.5, b.getMaxX(), 1e-6);
        assertEquals(2.5, b.getMinY(), 1e-6);
        assertEquals(9.5, b.getMaxY(), 1e-6);
    }

    @Test
    void implicitLineToAfterMoveToAndCompactNumbers() {
        Rectangle2D b = SvgPath.parse("M1 1 5 1-.5 4.5.5 3").getBounds2D();
        assertEquals(-.5, b.getMinX(), 1e-6);
        assertEquals(5, b.getMaxX(), 1e-6);
        assertEquals(4.5, b.getMaxY(), 1e-6);
        assertEquals(.5, SvgPath.parse("M0 0l.5.5").getCurrentPoint().getY(), 1e-6);
    }

    @Test
    void halfCircleArcStaysOnTheCircle() {
        // 从 (0,0) 到 (10,0)、半径 5 的半圆,sweep=1:往下鼓,最低点 (5,5)
        Path2D.Float p = SvgPath.parse("M0 0A5 5 0 0 1 10 0");
        Rectangle2D b = p.getBounds2D();
        assertEquals(0, b.getMinX(), 1e-4);
        assertEquals(10, b.getMaxX(), 1e-4);
        assertEquals(-5, b.getMinY(), 0.05);
        assertEquals(0, b.getMaxY(), 0.05);
        assertEquals(10, p.getCurrentPoint().getX(), 1e-6);
        assertEquals(0, p.getCurrentPoint().getY(), 1e-6);
    }

    @Test
    void arcFlagsMayBePackedWithoutSeparators() {
        Path2D.Float p = SvgPath.parse("M2 6a3.2 3.2 0 0 0 6.4 0");
        Path2D.Float packed = SvgPath.parse("M2 6a3.2 3.2 0 006.4 0");
        assertEquals(p.getBounds2D(), packed.getBounds2D());
        assertEquals(8.4, p.getCurrentPoint().getX(), 1e-5);
    }

    @Test
    void closedShapeContainsItsInterior() {
        Path2D.Float p = SvgPath.parse("M0 0H4V4H0Z");
        assertTrue(p.contains(2, 2));
        assertTrue(!p.contains(5, 2));
    }

    @Test
    void smoothCurveReflectsThePreviousControlPoint() {
        Path2D.Float p = SvgPath.parse("M0 0C0 4 4 4 4 0S8 -4 8 0");
        assertEquals(8, p.getCurrentPoint().getX(), 1e-6);
        assertTrue(p.getBounds2D().getMinY() < -1, "the second hump goes up");
    }

    @Test
    void unknownCommandIsAnError() {
        assertThrows(IllegalArgumentException.class, () -> SvgPath.parse("M0 0X1 1"));
        assertThrows(IllegalArgumentException.class, () -> SvgPath.parse("1 2"));
        assertThrows(IllegalArgumentException.class, () -> SvgPath.parse("M0 0 L"));
    }
}
