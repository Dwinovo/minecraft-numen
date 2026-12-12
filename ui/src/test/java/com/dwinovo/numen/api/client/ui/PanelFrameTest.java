package com.dwinovo.numen.api.client.ui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PanelFrameTest {

    @Test
    void bigWindowCapsThePanelAndCentersIt() {
        // 1920x1080、游戏界面 3:我们的缩放 2.75,虚拟尺寸 698x392
        PanelFrame f = PanelFrame.of(1920, 1080, 3f);
        assertEquals(2.75f, f.scale());
        assertEquals(698, f.virtualW());
        assertEquals(392, f.virtualH());
        assertEquals(426, f.w());
        assertEquals(280, f.h());
        assertEquals((698 - 426) / 2, f.x());
        assertEquals((392 - 280) / 2, f.y());
    }

    @Test
    void aWindowThatCannotHoldTheWholePanelGetsASmallerScaleBeforeASmallerPanel() {
        // 1280x720、游戏界面 2:2.5 放不下 280 高(720/318 = 2.26),让到 2.25,面板还是整块
        PanelFrame f = PanelFrame.of(1280, 720, 2f);
        assertEquals(2.25f, f.scale());
        assertEquals(426, f.w());
        assertEquals(280, f.h());
    }

    @Test
    void smallWindowLeavesTheMargins() {
        // 640x480、游戏界面 2:缩放让到底是 2,还放不下整块面板,面板变小;虚拟尺寸 320x240
        PanelFrame f = PanelFrame.of(640, 480, 2f);
        assertEquals(2f, f.scale());
        assertEquals(320 - PanelFrame.MARGIN_X, f.w());
        assertEquals(240 - PanelFrame.MARGIN_Y, f.h());
        assertEquals(PanelFrame.MARGIN_X / 2, f.x());
        assertEquals(PanelFrame.MARGIN_Y / 2, f.y());
    }
}
