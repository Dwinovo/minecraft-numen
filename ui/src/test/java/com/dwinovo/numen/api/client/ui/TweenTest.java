package com.dwinovo.numen.api.client.ui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TweenTest {

    @Test
    void sheetCurveIsMonotoneAndFrontLoaded() {
        assertEquals(0f, Ease.sheet(0f));
        assertEquals(1f, Ease.sheet(1f));
        float prev = 0f;
        for (int i = 1; i <= 20; i++) {
            float v = Ease.sheet(i / 20f);
            assertTrue(v >= prev, "monotone at " + i);
            prev = v;
        }
        assertTrue(Ease.sheet(0.25f) > 0.5f, "a sheet curve covers most of the way early");
    }

    @Test
    void bezierMatchesALinearCurve() {
        assertEquals(0.4f, Ease.bezier(0f, 0f, 1f, 1f, 0.4f), 1e-3f);
    }

    @Test
    void movesToTheTargetOverTheDuration() {
        Tween t = new Tween(0f);
        t.to(10f, 480, 1000);
        assertEquals(0f, t.at(1000));
        assertTrue(t.at(1240) > 5f && t.at(1240) < 10f);
        assertEquals(10f, t.at(1480));
        assertTrue(t.running(1100));
        assertFalse(t.running(1480));
    }

    @Test
    void retargetingStartsFromTheCurrentValue() {
        Tween t = new Tween(0f);
        t.to(10f, 480, 0);
        float mid = t.at(120);
        t.to(0f, 480, 120);
        assertEquals(mid, t.at(120), 1e-4f);
        assertEquals(0f, t.at(600), 1e-4f);
    }

    @Test
    void sameTargetDoesNotRestart() {
        Tween t = new Tween(0f);
        t.to(10f, 480, 0);
        float at = t.at(240);
        t.to(10f, 480, 240);
        assertEquals(at, t.at(240), 1e-6f);
    }

    @Test
    void zeroDurationSnaps() {
        Tween t = new Tween(0f);
        t.to(3f, 0, 5);
        assertEquals(3f, t.at(5));
    }
}
