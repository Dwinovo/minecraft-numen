package com.dwinovo.numen.api.client.ui.widget;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 一排点里选一档:点哪颗是哪档、按住能拖、左边写的是当前这一档。 */
class StepDotsTest {

    private final List<Integer> picked = new ArrayList<>();

    /** 五档,框 200×18:药丸宽 4×9+7+6=49,从 x=147 起;第 i 档的中心在 153.5+9i。 */
    private StepDots dots(int selected) {
        StepDots d = new StepDots(List.of(new StepDots.Step("Auto", "provider default"), new StepDots.Step("Off", ""),
                new StepDots.Step("Low", "level low"), new StepDots.Step("High", "level high"),
                new StepDots.Step("Max", "level max")), selected, picked::add);
        d.setBounds(0, 0, 200, 18);
        return d;
    }

    @Test
    void clickingADotPicksThatStepAndTheLeftmostIsTheFirst() {
        StepDots d = dots(3);
        assertTrue(d.mouseClicked(154, 9, 0));   // 最左一颗
        assertTrue(d.mouseReleased(154, 9, 0));
        assertTrue(d.mouseClicked(190, 9, 0));   // 最右一颗
        assertEquals(List.of(0, 4), picked);
        assertEquals(4, d.selected());
    }

    @Test
    void holdingAndDraggingFollowsThePointerAndStopsAtTheEnds() {
        StepDots d = dots(0);
        assertTrue(d.mouseClicked(163, 9, 0));        // 第 2 档
        assertTrue(d.mouseDragged(172, 30, 0, 0));    // 拖到第 3 档,指针离开了这一行也跟
        assertTrue(d.mouseDragged(400, 9, 0, 0));     // 拖过头:停在最后一档
        assertTrue(d.mouseReleased(400, 9, 0));
        assertFalse(d.mouseDragged(154, 9, 0, 0), "松手之后不再跟");
        assertEquals(List.of(1, 2, 4), picked);
    }

    @Test
    void aClickOutsideThePillOrOnTheCurrentStepChangesNothing() {
        StepDots d = dots(2);
        assertFalse(d.mouseClicked(40, 9, 0), "左边的字不是按钮");
        assertTrue(d.mouseClicked(172, 9, 0));        // 就是当前这一档
        assertTrue(picked.isEmpty());
    }

    @Test
    void theRowNamesTheCurrentStepAndWhatItDoes() {
        StepDots d = dots(3);
        WidgetTestSupport.FakeSurface s = new WidgetTestSupport.FakeSurface();
        d.render(s, WidgetTestSupport.C, -1, -1, 0);
        assertTrue(s.texts.containsAll(List.of("High", "level high")));
        // 一枚药丸、五颗小点、一颗钮;钮在第 4 档上
        assertEquals(7, s.rounds.stream().filter(r -> r[4] != 0).count());
        int[] knob = s.rounds.stream().filter(r -> r[2] == 7 && r[3] == 7).findFirst().orElseThrow();
        assertEquals(Math.round(153.5f + 27 - 3.5f), knob[0]);
    }
}
