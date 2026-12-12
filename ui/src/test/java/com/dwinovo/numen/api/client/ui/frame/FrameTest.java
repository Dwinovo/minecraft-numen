package com.dwinovo.numen.api.client.ui.frame;

import com.dwinovo.numen.api.client.ui.Ease;
import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.RecordingSurface;
import com.dwinovo.numen.api.client.ui.Tween;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FrameTest {

    private static final PanelPalette PAL = PanelPalette.of(true, PanelPalette.DEFAULT_ACCENT);

    private final RecordingSurface surface = new RecordingSurface();
    private final Frame frame = new Frame(ms -> ms);

    @Test
    void theLastRegisteredHitIsOnTop() {
        List<String> clicked = new ArrayList<>();
        frame.begin(surface, PAL, 0, 0, 0);
        frame.hit(0, 0, 100, 100, () -> clicked.add("below"));
        frame.hit(10, 10, 20, 20, () -> clicked.add("above"));
        assertTrue(frame.click(15, 15));
        assertTrue(frame.click(50, 50));
        assertFalse(frame.click(200, 200));
        assertEquals(List.of("above", "below"), clicked);
    }

    @Test
    void aNewFrameForgetsTheLastFramesHits() {
        frame.begin(surface, PAL, 0, 0, 0);
        frame.hit(0, 0, 10, 10, () -> { });
        frame.begin(surface, PAL, 0, 0, 16);
        assertFalse(frame.click(5, 5));
    }

    @Test
    void whatSticksOutOfTheClipTakesNoPointer() {
        frame.begin(surface, PAL, 5, 35, 0);
        frame.pushClip(0, 0, 100, 30);
        frame.hit(0, 20, 100, 20, () -> { }, "row");
        assertFalse(frame.over(0, 20, 100, 20), "the pointer is on the row but below the clip");
        frame.popClip();
        assertTrue(frame.click(5, 25));
        assertFalse(frame.click(5, 35));
        assertEquals("row", frame.tipAt(5, 25));
        assertNull(frame.tipAt(5, 35));
        assertEquals(0, surface.scissorDepth);
    }

    @Test
    void aFrameWithoutAPointerHoversNothing() {
        frame.begin(surface, PAL, 0);
        assertFalse(frame.over(-1000000, -1000000, 2000000, 2000000));
    }

    @Test
    void theWheelGoesToTheTopmostScrollArea() {
        double[] got = new double[2];
        frame.begin(surface, PAL, 0, 0, 0);
        frame.wheel(0, 0, 100, 100, d -> got[0] += d);
        frame.wheel(0, 0, 50, 50, d -> got[1] += d);
        assertTrue(frame.scroll(10, 10, 1));
        assertTrue(frame.scroll(80, 80, -2));
        assertFalse(frame.scroll(200, 200, 1));
        assertEquals(-2, got[0]);
        assertEquals(1, got[1]);
    }

    @Test
    void hoverStartsAtZeroAndAnimStartsOnItsTarget() {
        frame.begin(surface, PAL, 0, 0, 0);
        assertEquals(0f, frame.hover("row", true));
        assertEquals(1f, frame.anim("selected", 1f, Ease.T1, Tween.Curve.SHEET));
        frame.begin(surface, PAL, 0, 0, Ease.T1);
        assertEquals(1f, frame.hover("row", true));
    }

    @Test
    void reducedMotionArrivesAtOnce() {
        Frame still = new Frame(ms -> 0);
        still.begin(surface, PAL, 0, 0, 0);
        still.hover("row", true);
        still.begin(surface, PAL, 0, 0, 1);
        assertEquals(1f, still.hover("row", true));
    }

    @Test
    void nearlyInvisibleTextAndIconsAreNotDrawn() {
        frame.begin(surface, PAL, 0, 0, 0);
        frame.text("faint", 0, 0, 0x07FFFFFF);
        frame.text("shown", 0, 0, 0x08FFFFFF);
        frame.icon("faint", 0, 0, 10, 0x03FFFFFF, 0f);
        frame.icon("shown", 0, 0, 10, 0x04FFFFFF, 0f);
        assertEquals(List.of("shown"), surface.texts);
        assertEquals(List.of("shown"), surface.icons);
    }
}
