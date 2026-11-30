package com.dwinovo.numen.api.client.ui.part;

import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.RecordingSurface;
import com.dwinovo.numen.api.client.ui.RowPlace;
import com.dwinovo.numen.api.client.ui.frame.Frame;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 页上的一行几选一:点哪格报哪格;置灰时点不动,指着说为什么。 */
class PageKitSegmentRowTest {

    private static final PanelPalette PAL = PanelPalette.of(true, PanelPalette.DEFAULT_ACCENT);
    private static final List<String> MODES = List.of("Survival", "Creative");
    private static final int W = 240;

    private final Frame frame = new Frame(ms -> ms);
    private final List<Integer> picked = new ArrayList<>();

    private void draw(boolean live) {
        frame.begin(new RecordingSurface(), PAL, 0, 0, 0);
        PageKit.segmentRow(frame, "mode", 0, 0, W, "Game mode", MODES, null, 0, RowPlace.ONLY, "Needs cheats", live ? picked::add : null);
    }

    @Test
    void aClickOnACellPicksIt() {
        draw(true);
        // 分段钮贴着行的右边:右半是第二格,再往左是第一格
        assertTrue(frame.click(W - 20, PageKit.ROW_H / 2.0));
        assertTrue(frame.click(W - 80, PageKit.ROW_H / 2.0));
        assertEquals(List.of(1, 0), picked);
        assertNull(frame.tipAt(W - 20, PageKit.ROW_H / 2.0), "能选的时候不说话");
    }

    @Test
    void aLockedRowPicksNothingAndSaysWhy() {
        draw(false);
        frame.click(W - 20, PageKit.ROW_H / 2.0);
        assertTrue(picked.isEmpty());
        assertEquals("Needs cheats", frame.tipAt(20, PageKit.ROW_H / 2.0));
        assertEquals("Needs cheats", frame.tipAt(W - 20, PageKit.ROW_H / 2.0));
    }
}
