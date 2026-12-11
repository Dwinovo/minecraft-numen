package com.dwinovo.numen.api.client.ui.mc;

import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * 按当前位姿开裁剪框。面板自己缩放(见 NumenScreen)后画的一切都是虚拟单位;原版的 {@code GuiGraphicsExtractor.enableScissor}
 * 自己把矩形经位姿换成游戏的界面像素,所以这里直接交给它,不能再换一遍。界面里所有开裁剪框的地方都走这里,关还是
 * {@code GuiGraphicsExtractor.disableScissor}。
 */
public final class Scissors {

    private Scissors() {}

    public static void enable(GuiGraphicsExtractor g, int x0, int y0, int x1, int y1) {
        g.enableScissor(x0, y0, x1, y1);
    }
}
