package com.dwinovo.numen.api.client.ui.mc;

import com.dwinovo.numen.api.client.ui.PanelFrame;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Numen 自己那套缩放下的画法。游戏的"界面尺寸"只管原版的东西;面板、快捷输入、按住说话按 Numen 的缩放画(见 {@code UiScale}):
 * 夹在 {@link #enter} 与 {@link #exit} 之间画的一切都用虚拟单位,位姿整体缩 {@link #k} 倍,贴图按 Numen 的缩放烘。
 * 指针从游戏的界面像素换成虚拟单位问 {@link #virtual}。按这套缩放画的地方都从这里进,缩放怎么定只此一处。
 *
 * @param frame 这个窗口里 Numen 的缩放、虚拟宽高与面板的位置
 * @param k     一个虚拟单位合多少个游戏的界面像素
 */
public record NumenSpace(PanelFrame frame, float k) {

    /** 按此刻的窗口与游戏的界面尺寸算。 */
    public static NumenSpace now() {
        var window = Minecraft.getInstance().getWindow();
        float gameScale = (float) window.getGuiScale();
        PanelFrame frame = PanelFrame.of(window.getWidth(), window.getHeight(), gameScale);
        return new NumenSpace(frame, frame.scale() / gameScale);
    }

    /** 之后画的一切都是虚拟单位,直到 {@link #exit}。 */
    public void enter(GuiGraphicsExtractor g) {
        g.pose().pushMatrix();
        g.pose().scale(k, k);
        VectorTextures.scope(frame.scale());
    }

    public void exit(GuiGraphicsExtractor g) {
        VectorTextures.unscope();
        g.pose().popMatrix();
    }

    /** 屏幕上的一段长度或一个坐标(游戏的界面像素)换成虚拟单位。 */
    public double virtual(double screenPx) {
        return screenPx / k;
    }
}
