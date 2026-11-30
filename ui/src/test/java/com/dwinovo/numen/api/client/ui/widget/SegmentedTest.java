package com.dwinovo.numen.api.client.ui.widget;

import com.dwinovo.numen.api.client.ui.RecordingSurface;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** 分段钮的格子:每格等宽、按最长的字给宽;一个横坐标落在哪格;选中的块正好盖住它那一格的四条边。 */
class SegmentedTest {

    private static final Segmented.Inks INKS = new Segmented.Inks(0x11111111, 0x22222222, 0x33333333, -1, -1, -1);
    private static final List<String> THREE = List.of("Allow", "Ask", "Deny");

    @Test
    void theWidthFitsTheLongestLabelInEveryCell() {
        // 每个字宽 6:最长的"询问一下"24,加内边距 12,三格再留出两头的线
        assertEquals((24 + 12) * 3 + 2, Segmented.widthFor(List.of("允许", "询问一下", "拒绝"), s -> s.length() * 6));
    }

    @Test
    void aPointFallsInTheCellItIsOver() {
        // 宽 82、两格:各占一半
        assertEquals(0, Segmented.cellAt(10, 82, 2, 10 + 5));
        assertEquals(1, Segmented.cellAt(10, 82, 2, 10 + 60));
        assertEquals(10 + 41, Segmented.cellLeft(10, 82, 2, 1));
        assertEquals(10 + 82, Segmented.cellLeft(10, 82, 2, 2), "the last edge is the right end of the control");
    }

    @Test
    void theCellsAtTheEdgesTakeThePointsOnTheBorder() {
        assertEquals(0, Segmented.cellAt(10, 82, 2, 10));
        assertEquals(1, Segmented.cellAt(10, 82, 2, 91));
    }

    /** 画出来的那一块:底色是 {@code fill} 的那个圆角矩形。 */
    private static RecordingSurface.Rect block(float knob) {
        RecordingSurface s = new RecordingSurface();
        Segmented.paint(s, INKS, null, THREE, 10, 5, 100, Segmented.H, knob, -1);
        return s.rects.stream().filter(r -> r.fill() == INKS.fill()).findFirst().orElseThrow();
    }

    @Test
    void theBlockOnAnEndCellSitsOnTheFrame() {
        // 假画布的发丝线宽 1:宽 100 的钮,三格,线在 10、43、76、109
        RecordingSurface.Rect first = block(0f);
        assertEquals(10f, first.x(), 1e-4, "the first cell starts at the frame's left edge");
        assertEquals(5f, first.y(), 1e-4);
        assertEquals(Segmented.H, first.h(), 1e-4, "it is as tall as the frame");
        RecordingSurface.Rect last = block(2f);
        assertEquals(110f, last.x() + last.w(), 1e-4, "the last cell ends at the frame's right edge");
    }

    @Test
    void theBlockCoversTheDividersOnBothSidesOfItsCell() {
        RecordingSurface s = new RecordingSurface();
        Segmented.paint(s, INKS, null, THREE, 10, 5, 100, Segmented.H, 1f, -1);
        // 两道格线:底色是线色、没有描边的细条,夹在外框的上下两条边之间
        List<RecordingSurface.Rect> dividers = s.rects.stream().filter(r -> r.fill() == INKS.line() && r.stroke() == 0).toList();
        assertEquals(2, dividers.size());
        assertEquals(5f + 1f, dividers.get(0).y(), 1e-4, "a divider stays clear of the frame's top line");
        assertEquals(Segmented.H - 2f, dividers.get(0).h(), 1e-4);
        RecordingSurface.Rect middle = s.rects.stream().filter(r -> r.fill() == INKS.fill()).findFirst().orElseThrow();
        assertEquals(dividers.get(0).x(), middle.x(), 1e-4, "its left edge is the left divider's");
        assertEquals(dividers.get(1).x() + dividers.get(1).w(), middle.x() + middle.w(), 1e-4, "its right edge is the right divider's");
    }
}
