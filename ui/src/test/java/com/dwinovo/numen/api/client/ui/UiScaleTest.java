package com.dwinovo.numen.api.client.ui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class UiScaleTest {

    @Test
    void aNotchAboveTheGameUpToTwoThenGrowsByAQuarterStep() {
        assertEquals(1.125f, UiScale.ours(1f));
        assertEquals(2.25f, UiScale.ours(2f));
        assertEquals(2.5f, UiScale.ours(3f));
        assertEquals(2.75f, UiScale.ours(4f));
        assertEquals(3f, UiScale.ours(5f));
    }

    @Test
    void factorIsOursOverTheGames() {
        assertEquals(1.125f, UiScale.factor(2f), 1e-6f);
        assertEquals(2.5f / 3f, UiScale.factor(3f), 1e-6f);
        assertEquals(0.6875f, UiScale.factor(4f), 1e-6f);
    }
}
