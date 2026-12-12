package com.dwinovo.numen.api.mixin.inject;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.state.gui.GuiRenderState;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * {@code GuiGraphicsExtractor} 的渲染状态:界面的一整块要画进离屏画布时({@code Layer}),先把画布手里的状态换成一份私有的,
 * 画完再换回来;自己的四边形也要往同一个状态里提交。
 */
@Mixin(GuiGraphicsExtractor.class)
public interface GuiGraphicsAccessor {

    @Accessor("guiRenderState")
    GuiRenderState numen$state();

    @Mutable
    @Accessor("guiRenderState")
    void numen$setState(GuiRenderState state);
}
