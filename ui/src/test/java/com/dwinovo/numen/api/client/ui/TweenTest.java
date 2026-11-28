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

    @Test
    void springCurveOvershootsAndCssCurveDoesNot() {
        float max = 0f;
        for (int i = 0; i <= 100; i++) max = Math.max(max, Ease.spring(i / 100f));
        assertTrue(max > 1.05f, "the spring goes past the end, got " + max);
        assertEquals(1f, Ease.spring(1f));
        for (int i = 0; i <= 100; i++) assertTrue(Ease.css(i / 100f) <= 1.0001f);
        assertEquals(0.5f, Ease.inOut(0.5f), 1e-3f, "ease-in-out is symmetric");
    }

    @Test
    void changingTheCurveMidFlightDoesNotJump() {
        Tween t = new Tween(0f);
        t.to(1f, 480, 0, Tween.Curve.SPRING);
        float mid = t.at(150);
        t.to(0f, 480, 150, Tween.Curve.SHEET);
        assertEquals(mid, t.at(150), 1e-4f, "the value at the moment of the change is kept");
    }

    @Test
    void runsAtTheSameTimeWhateverTheFrameRate() {
        Tween a = new Tween(0f), b = new Tween(0f);
        a.to(1f, 320, 0);
        b.to(1f, 320, 0);
        // 采样的帧率不同,同一时刻的值一样:值只取决于时刻
        for (long t = 0; t <= 320; t += 7) a.at(t);
        assertEquals(a.at(200), b.at(200), 1e-6f);
    }

    @Test
    void turningBackHalfwayTakesOnlyAsLongAsItWentOut() {
        Tween t = new Tween(0f);
        t.to(1f, 320, 0);
        float out = t.at(40);
        t.to(0f, 320, 40);
        assertTrue(out > 0.1f && out < 0.9f);
        long back = 40 + Math.round(320 * out);
        assertEquals(0f, t.at(back + 2), 1e-3f, "back at the start after the shortened time");
        assertTrue(t.at(40 + 5) < out, "and on its way meanwhile");
    }
}
