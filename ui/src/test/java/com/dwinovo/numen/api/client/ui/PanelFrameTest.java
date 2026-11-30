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
    void smallWindowLeavesTheMargins() {
        // 640x480、游戏界面 2:我们的缩放 2.5,虚拟尺寸 256x192
        PanelFrame f = PanelFrame.of(640, 480, 2f);
        assertEquals(256 - PanelFrame.MARGIN_X, f.w());
        assertEquals(192 - PanelFrame.MARGIN_Y, f.h());
        assertEquals(PanelFrame.MARGIN_X / 2, f.x());
        assertEquals(PanelFrame.MARGIN_Y / 2, f.y());
    }
}
