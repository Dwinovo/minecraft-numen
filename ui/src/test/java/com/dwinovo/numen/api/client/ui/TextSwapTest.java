package com.dwinovo.numen.api.client.ui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TextSwapTest {

    @Test
    void fadesOutSwapsThenFadesIn() {
        TextSwap swap = new TextSwap("old");
        assertEquals("old", swap.text("old", 0, false));
        assertEquals("old", swap.text("new", 10, false));
        assertTrue(swap.alpha(10 + TextSwap.HALF_MS / 2) < 1f);
        // 淡出走完:换字,开始淡入
        assertEquals("old", swap.text("new", 10 + TextSwap.HALF_MS - 1, false));
        assertEquals("new", swap.text("new", 10 + TextSwap.HALF_MS + 1, false));
        assertTrue(swap.alpha(10 + TextSwap.HALF_MS + 1 + TextSwap.HALF_MS) > 0.99f);
    }

    @Test
    void reducedMotionSwapsAtOnce() {
        TextSwap swap = new TextSwap("a");
        assertEquals("b", swap.text("b", 0, true));
        assertEquals(1f, swap.alpha(0), 1e-4);
    }
}
