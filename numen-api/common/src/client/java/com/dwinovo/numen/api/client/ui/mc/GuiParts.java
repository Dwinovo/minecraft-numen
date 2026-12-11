package com.dwinovo.numen.api.client.ui.mc;

import com.dwinovo.numen.api.mixin.inject.GuiGraphicsAccessor;
import com.dwinovo.numen.api.mixin.inject.ScissorStackAccessor;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.state.GuiRenderState;

/** {@code GuiGraphics} 里原版不公开的两样:往哪份渲染状态里提交,与此刻的裁剪框。 */
final class GuiParts {

    private GuiParts() {}

    static GuiRenderState state(GuiGraphics g) {
        return ((GuiGraphicsAccessor) g).numen$state();
    }

    static void setState(GuiGraphics g, GuiRenderState state) {
        ((GuiGraphicsAccessor) g).numen$setState(state);
    }

    /** 此刻的裁剪框(位姿已经算进去的屏幕坐标);没开裁剪框是 null。 */
    static ScreenRectangle scissor(GuiGraphics g) {
        return ((ScissorStackAccessor) ((GuiGraphicsAccessor) g).numen$scissorStack()).numen$peek();
    }
}
