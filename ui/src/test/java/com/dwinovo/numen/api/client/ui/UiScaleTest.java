package com.dwinovo.numen.api.client.ui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class UiScaleTest {

    @Test
    void aNotchAboveTheGameUpToTwoThenGrowsByAQuarterStep() {
        assertEquals(1.25f, UiScale.ours(1f));
        assertEquals(2.5f, UiScale.ours(2f));
        assertEquals(2.75f, UiScale.ours(3f));
        assertEquals(3f, UiScale.ours(4f));
        assertEquals(3.25f, UiScale.ours(5f));
    }

    @Test
    void itGivesWayToTheWindowAStepAtATimeButNotBelowTheGamesOwnScale() {
        assertEquals(2.5f, UiScale.within(2f, 3.4f), "窗口放得下:用放大的那一档");
        assertEquals(2.5f, UiScale.within(2f, 2.5f));
        assertEquals(2.25f, UiScale.within(2f, 2.26f), "放不下:让到放得下的那一档");
        assertEquals(2f, UiScale.within(2f, 2.1f));
        assertEquals(2f, UiScale.within(2f, 1.5f), "最低让到游戏自己的:再小点阵字就缺笔画");
        assertEquals(1f, UiScale.within(1f, 0.6f));
    }

    @Test
    void aScaleThatIsAlreadyNoBiggerThanTheGamesStays() {
        assertEquals(3f, UiScale.within(4f, 2f), "界面尺寸 4:我们的 3 本来就比它小");
        assertEquals(3.25f, UiScale.within(5f, 1f));
    }
}
