package com.dwinovo.numen.api.client.ui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SpringTest {

    @Test
    void settlesOnTargetWithOvershootWhenUnderdamped() {
        Spring s = new Spring(0f, 340f, 13f);
        s.target = 1f;
        float peak = 0f;
        for (int i = 0; i < 300; i++) {
            s.step(1f / 60f, false);
            peak = Math.max(peak, s.x);
        }
        assertTrue(peak > 1.05f, "an underdamped spring pops past the target");
        assertEquals(1f, s.x, 1e-3f);
        assertTrue(s.settled(1e-2f, 1e-2f));
    }

    @Test
    void reducedMotionSnapsToTarget() {
        Spring s = new Spring(0f, 180f, 20f);
        s.target = 5f;
        s.v = 9f;
        s.step(1f / 60f, true);
        assertEquals(5f, s.x);
        assertEquals(0f, s.v);
    }

    @Test
    void largeStepsStayBounded() {
        Spring s = new Spring(0f, 340f, 13f);
        s.target = 1f;
        for (int i = 0; i < 200; i++) s.step(1f / 30f, false);
        assertEquals(1f, s.x, 1e-3f);
    }

    @Test
    void snapPlacesAtRest() {
        Spring s = new Spring(0f, 180f, 20f);
        s.v = 3f;
        s.snap(7f);
        assertEquals(7f, s.x);
        assertEquals(7f, s.target);
        assertEquals(0f, s.v);
    }
}
