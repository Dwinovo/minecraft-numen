package com.dwinovo.numen.api.mixin.inject;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.render.state.GuiRenderState;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * {@code GuiGraphics} 的渲染状态:界面的一整块要画进离屏画布时({@code Layer}),先把画布手里的状态换成一份私有的,
 * 画完再换回来;自己的四边形也要往同一个状态里提交。
 */
@Mixin(GuiGraphics.class)
public interface GuiGraphicsAccessor {

    @Accessor("guiRenderState")
    GuiRenderState numen$state();

    @Mutable
    @Accessor("guiRenderState")
    void numen$setState(GuiRenderState state);
}
