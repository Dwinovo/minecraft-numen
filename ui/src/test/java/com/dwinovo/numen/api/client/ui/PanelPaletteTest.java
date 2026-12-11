package com.dwinovo.numen.api.client.ui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PanelPaletteTest {

    @Test
    void darkAndLightHaveTheirOwnTextAndTheSameAccent() {
        PanelPalette d = PanelPalette.of(true, PanelPalette.DEFAULT_ACCENT);
        PanelPalette l = PanelPalette.of(false, PanelPalette.DEFAULT_ACCENT);
        assertEquals(0xFFF3F3F5, d.text());
        assertEquals(0xFF111114, l.text());
        assertEquals(d.accent(), l.accent());
    }

    @Test
    void fadeScalesAlphaOnly() {
        assertEquals(0x00112233, PanelPalette.fade(0xFF112233, -1f));
        assertEquals(0xFF112233, PanelPalette.fade(0xFF112233, 2f));
        assertEquals(0x80112233, PanelPalette.fade(0xFF112233, 128f / 255f));
    }
}
