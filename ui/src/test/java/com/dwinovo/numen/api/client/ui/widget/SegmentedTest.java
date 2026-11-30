package com.dwinovo.numen.api.client.ui.widget;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 分段钮:每格等宽、按最长的字给宽;点哪格报哪格。 */
class SegmentedTest {

    private static final List<String> MODES = List.of("生存", "创造");

    @Test
    void theWidthFitsTheLongestLabelInEveryCell() {
        // 每个字宽 6:最长的"询问一下"24,加内边距 12,三格再加两侧描边
        assertEquals((24 + 12) * 3 + 2, Segmented.widthFor(List.of("允许", "询问一下", "拒绝"), s -> s.length() * 6));
    }

    @Test
    void aClickPicksTheCellUnderIt() {
        AtomicInteger picked = new AtomicInteger(-1);
        UiRoot root = new UiRoot();
        Segmented seg = root.add(new Segmented(MODES, () -> 0, picked::set));
        seg.setBounds(10, 0, 82, Segmented.H);
        assertTrue(root.mouseClicked(10 + 60, 5, 0));
        assertEquals(1, picked.get());
        assertTrue(root.mouseClicked(10 + 5, 5, 0));
        assertEquals(0, picked.get());
    }

    @Test
    void aDisabledOneTakesNoClick() {
        AtomicInteger picked = new AtomicInteger(-1);
        UiRoot root = new UiRoot();
        Segmented seg = root.add(new Segmented(MODES, () -> 0, picked::set));
        seg.setBounds(0, 0, 82, Segmented.H);
        seg.setEnabled(false);
        assertFalse(root.mouseClicked(60, 5, 0));
        assertEquals(-1, picked.get());
    }

    @Test
    void theCellsAtTheEdgesTakeThePointsOnTheBorder() {
        assertEquals(0, Segmented.cellAt(10, 82, 2, 10));
        assertEquals(1, Segmented.cellAt(10, 82, 2, 91));
    }
}
