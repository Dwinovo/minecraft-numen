package com.dwinovo.numen.api.client.ui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PanelFrameTest {

    @Test
    void bigWindowCapsThePanelAndCentersIt() {
        // 1920x1080、游戏界面 3:我们的缩放 2.5,虚拟尺寸 768x432
        PanelFrame f = PanelFrame.of(1920, 1080, 3f);
        assertEquals(2.5f, f.scale());
        assertEquals(768, f.virtualW());
        assertEquals(432, f.virtualH());
        assertEquals(426, f.w());
        assertEquals(280, f.h());
        assertEquals((768 - 426) / 2, f.x());
        assertEquals((432 - 280) / 2, f.y());
    }

    @Test
    void smallWindowLeavesTheMargins() {
        // 640x480、游戏界面 2:我们的缩放 2.25,虚拟尺寸 284x213
        PanelFrame f = PanelFrame.of(640, 480, 2f);
        assertEquals(284 - PanelFrame.MARGIN_X, f.w());
        assertEquals(213 - PanelFrame.MARGIN_Y, f.h());
        assertEquals(PanelFrame.MARGIN_X / 2, f.x());
        assertEquals(PanelFrame.MARGIN_Y / 2, f.y());
    }
}
