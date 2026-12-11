package com.dwinovo.numen.api.client.ui.widget;

import org.junit.jupiter.api.Test;


import static com.dwinovo.numen.api.client.ui.widget.WidgetTestSupport.C;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 折叠节抬头:箭头跟着 {@link Reveal} 转,状态不在控件自己手里。 */
class DisclosureTest {

    private static WidgetTestSupport.FakeSurface draw(Reveal reveal) {
        Disclosure d = new Disclosure("高级设置", reveal);
        d.setBounds(20, 40, 200, 18);
        WidgetTestSupport.FakeSurface s = new WidgetTestSupport.FakeSurface();
        d.render(s, C, -1, -1, 0);
        return s;
    }

    /** 箭头那一笔转了多少度。 */
    private static float turn(WidgetTestSupport.FakeSurface s) {
        Object[] icon = s.icons.get(0);
        assertEquals("right", icon[0], "箭头是那枚朝右的 ›");
        return (float) icon[4];
    }

    @Test
    void collapsedPointsRightAndExpandedPointsDown() {
        assertEquals(0f, turn(draw(new Reveal())), "收着:朝右");
        Reveal open = new Reveal();
        open.snap(true);
        assertEquals(90f, turn(draw(open)), "展开:顺时针转到朝下");
    }

    @Test
    void midwayItIsNeitherEnd() {
        Reveal r = new Reveal();
        r.setOpen(true);
        r.step(0);
        r.step(Reveal.MS / 2);
        float mid = turn(draw(r));
        assertTrue(mid > 0f && mid < 90f, "过渡中是转到一半的样子");
    }

    @Test
    void theTitleIsFollowedByARuleThatRunsToTheRowEnd() {
        WidgetTestSupport.FakeSurface s = draw(new Reveal());
        assertTrue(s.texts.contains("高级设置"), "标题照写");
        int[] rule = s.rects.get(s.rects.size() - 1);
        assertEquals(1, rule[3], "细线只有一像素高");
        assertEquals(20 + 200, rule[0] + rule[2], "一直画到这一行的右边沿");
    }

    @Test
    void clickingFlipsTheRevealTheControlKeepsNoStateOfItsOwn() {
        Reveal r = new Reveal();
        Disclosure d = new Disclosure("高级设置", r);
        d.setBounds(20, 40, 200, 18);

        assertTrue(d.mouseClicked(25, 45, 0), "点在抬头上就算它的");
        assertTrue(r.open(), "点击翻宿主手里的开合");
        assertFalse(r.value() > 0f, "翻过去只是改了目标,高度要等按帧推进");
    }
}
