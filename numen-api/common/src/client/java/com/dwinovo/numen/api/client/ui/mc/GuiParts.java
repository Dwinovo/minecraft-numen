package com.dwinovo.numen.api.client.ui.mc;

import com.dwinovo.numen.api.mixin.inject.GuiGraphicsAccessor;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.renderer.state.gui.GuiRenderState;

/** {@code GuiGraphicsExtractor} 里原版不公开的两样:往哪份渲染状态里提交,与此刻的裁剪框。 */
final class GuiParts {

    private GuiParts() {}

    static GuiRenderState state(GuiGraphicsExtractor g) {
        return ((GuiGraphicsAccessor) g).numen$state();
    }

    static void setState(GuiGraphicsExtractor g, GuiRenderState state) {
        ((GuiGraphicsAccessor) g).numen$setState(state);
    }

    /** 此刻的裁剪框(位姿已经算进去的屏幕坐标);没开裁剪框是 null。 */
    static ScreenRectangle scissor(GuiGraphicsExtractor g) {
        return ((GuiScissor) g).numen$scissor();
    }
}
