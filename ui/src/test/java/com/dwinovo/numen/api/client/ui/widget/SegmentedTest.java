package com.dwinovo.numen.api.client.ui.widget;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** 分段钮的格子:每格等宽、按最长的字给宽;一个横坐标落在哪格。 */
class SegmentedTest {

    @Test
    void theWidthFitsTheLongestLabelInEveryCell() {
        // 每个字宽 6:最长的"询问一下"24,加内边距 12,三格再加两侧描边
        assertEquals((24 + 12) * 3 + 2, Segmented.widthFor(List.of("允许", "询问一下", "拒绝"), s -> s.length() * 6));
    }

    @Test
    void aPointFallsInTheCellItIsOver() {
        // 宽 82、两格:每格 40,从左缘里面 1 起
        assertEquals(0, Segmented.cellAt(10, 82, 2, 10 + 5));
        assertEquals(1, Segmented.cellAt(10, 82, 2, 10 + 60));
        assertEquals(10 + 1 + 40, Segmented.cellLeft(10, 82, 2, 1));
    }

    @Test
    void theCellsAtTheEdgesTakeThePointsOnTheBorder() {
        assertEquals(0, Segmented.cellAt(10, 82, 2, 10));
        assertEquals(1, Segmented.cellAt(10, 82, 2, 91));
    }
}
