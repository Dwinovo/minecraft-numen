package com.dwinovo.numen.api.client.ui.mc;

import net.minecraft.client.gui.navigation.ScreenRectangle;

/** {@code GuiGraphicsExtractor} 此刻的裁剪框(位姿已经算进去的屏幕坐标)。由 {@code MixinGuiGraphics} 实现在 {@code GuiGraphicsExtractor} 上。 */
public interface GuiScissor {

    /** 此刻的裁剪框;没开过裁剪框或栈空时是 null。 */
    ScreenRectangle numen$scissor();
}
