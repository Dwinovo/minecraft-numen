package com.dwinovo.numen.api.client.ui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HeadMotionTest {

    private static final float DT = 1f / 60f;

    private static long run(HeadMotion m, boolean busy, HeadMotion.Look look, long fromMs, int frames) {
        long t = fromMs;
        for (int i = 0; i < frames; i++) {
            t += 16;
            m.update(busy, look, t, DT, false);
        }
        return t;
    }

    @Test
    void idleHeadFacesFront() {
        HeadMotion m = new HeadMotion(false, 0f);
        run(m, false, null, 0, 120);
        HeadPose p = m.pose();
        assertEquals(0f, p.yawDeg(), 1e-2f);
        assertEquals(0f, p.pitchDeg(), 1e-2f);
        assertEquals(1f, p.scale(), 1e-3f);
        assertEquals(0f, m.shadow(), 1e-3f);
    }

    @Test
    void hoverTurnsTowardThePointerAndGrowsSlightly() {
        HeadMotion m = new HeadMotion(false, 0f);
        run(m, false, new HeadMotion.Look(32f, 26f), 0, 240);
        HeadPose p = m.pose();
        assertEquals(32f, p.yawDeg(), 0.5f);
        assertEquals(26f, p.pitchDeg(), 0.5f);
        assertEquals(1.08f, p.scale(), 0.01f);
        assertTrue(p.lift() < 0f, "looking lifts the head a little");
    }

    @Test
    void busyHeadShrinksSpinsAndCastsAShadow() {
        HeadMotion m = new HeadMotion(false, 0f);
        long t = run(m, true, null, 0, 120);
        float yawA = m.pose().yawDeg();
        run(m, true, null, t, 10);
        assertTrue(m.pose().yawDeg() > yawA, "the dropped item keeps turning");
        assertEquals(0.5f, m.pose().scale(), 0.02f);
        assertEquals(1f, m.shadow(), 0.02f);
    }

    @Test
    void busyToIdleTurnsBackToFrontAndPopsToSize() {
        HeadMotion m = new HeadMotion(true, 0f);
        long t = run(m, true, null, 0, 90);
        float peak = 0f;
        for (int i = 0; i < 300; i++) {
            t += 16;
            m.update(false, null, t, DT, false);
            peak = Math.max(peak, m.pose().scale());
        }
        HeadPose p = m.pose();
        assertEquals(0f, p.yawDeg(), 0.5f);
        assertEquals(1f, p.scale(), 0.01f);
        assertTrue(peak > 1.02f, "back to size with a bounce");
    }

    @Test
    void reducedMotionSnapsToTheTarget() {
        HeadMotion m = new HeadMotion(false, 0f);
        m.update(true, null, 16, DT, true);
        assertEquals(0.5f, m.pose().scale(), 1e-4f);
        assertEquals(0f, m.pose().yawDeg(), 1e-4f);
    }

    @Test
    void lookAtScalesWithDistanceAndClamps() {
        HeadMotion.Look near = HeadMotion.lookAt(8f, 0f, 16f);
        assertEquals(8f / (16f * 1.6f) * 32f, near.yawDeg(), 1e-3f);
        HeadMotion.Look far = HeadMotion.lookAt(-500f, -500f, 16f);
        assertEquals(-32f, far.yawDeg(), 1e-3f);
        assertEquals(26f, far.pitchDeg(), 1e-3f);
    }

    @Test
    void controllerKeepsStatePerKey() {
        HeadMotions heads = new HeadMotions();
        HeadMotion a = heads.step("row:ember", false, null, 0, false);
        HeadMotion again = heads.step("row:ember", true, null, 16, false);
        HeadMotion other = heads.step("pane:ember", false, null, 16, false);
        assertTrue(a == again, "a rebuilt widget picks up the same head state");
        assertTrue(a != other);
        assertTrue(again.busy());
    }
}
