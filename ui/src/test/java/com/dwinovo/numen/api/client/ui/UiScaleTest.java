package com.dwinovo.numen.api.client.ui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class UiScaleTest {

    @Test
    void followsTheGameUpToTwoThenGrowsByAQuarterStep() {
        assertEquals(1f, UiScale.ours(1f));
        assertEquals(2f, UiScale.ours(2f));
        assertEquals(2.25f, UiScale.ours(3f));
        assertEquals(2.5f, UiScale.ours(4f));
        assertEquals(2.75f, UiScale.ours(5f));
    }

    @Test
    void factorIsOursOverTheGames() {
        assertEquals(1f, UiScale.factor(2f));
        assertEquals(0.75f, UiScale.factor(3f), 1e-6f);
        assertEquals(0.625f, UiScale.factor(4f), 1e-6f);
    }
}
