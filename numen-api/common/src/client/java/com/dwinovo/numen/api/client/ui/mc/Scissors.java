package com.dwinovo.numen.api.client.ui.mc;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.joml.Matrix3x2f;

/**
 * 按当前位姿开裁剪框。面板自己缩放(见 NumenScreen)后画的一切都是虚拟单位,所以裁剪框要先经位姿的平移与缩放换成游戏的界面像素,
 * 取整朝外(左上朝下取、右下朝上取),框边上的那一个像素不被裁掉。原版的 {@code GuiGraphicsExtractor.enableScissor} 自己也会把矩形经位姿
 * 换一遍,而且宽高朝下取整(右、下两条边会少一个像素),所以交给它时位姿先归一,它拿到的就是这里算好的那个框。
 * 界面里所有开裁剪框的地方都走这里,关还是 {@code GuiGraphicsExtractor.disableScissor}。
 */
public final class Scissors {

    private Scissors() {}

    public static void enable(GuiGraphicsExtractor g, int x0, int y0, int x1, int y1) {
        Matrix3x2f m = g.pose();
        float sx = m.m00(), sy = m.m11(), tx = m.m20(), ty = m.m21();
        int ax = (int) Math.floor(x0 * sx + tx), ay = (int) Math.floor(y0 * sy + ty);
        int bx = (int) Math.ceil(x1 * sx + tx), by = (int) Math.ceil(y1 * sy + ty);
        g.pose().pushMatrix();
        g.pose().identity();
        g.enableScissor(ax, ay, bx, by);
        g.pose().popMatrix();
    }
}
