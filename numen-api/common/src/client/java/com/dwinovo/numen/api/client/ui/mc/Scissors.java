package com.dwinovo.numen.api.client.ui.mc;

import net.minecraft.client.gui.GuiGraphics;
import org.joml.Matrix4f;

/**
 * 按当前位姿开裁剪框。原版 1.21.1 的 {@code GuiGraphics.enableScissor} 不认位姿(它的参数就是游戏界面像素),
 * 而面板自己缩放(见 NumenScreen)后画的一切都是虚拟单位,所以裁剪框要先经位姿的平移与缩放换成游戏的界面像素。
 * 界面里所有开裁剪框的地方都走这里,关还是 {@code GuiGraphics.disableScissor}。
 */
public final class Scissors {

    private Scissors() {}

    public static void enable(GuiGraphics g, int x0, int y0, int x1, int y1) {
        Matrix4f m = g.pose().last().pose();
        float sx = m.m00(), sy = m.m11(), tx = m.m30(), ty = m.m31();
        int ax = (int) Math.floor(x0 * sx + tx), ay = (int) Math.floor(y0 * sy + ty);
        int bx = (int) Math.ceil(x1 * sx + tx), by = (int) Math.ceil(y1 * sy + ty);
        g.enableScissor(ax, ay, bx, by);
    }
}
