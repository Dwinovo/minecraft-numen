package com.dwinovo.numen.api.mixin.inject;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.render.state.GuiRenderState;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * {@code GuiGraphics} 的渲染状态与裁剪栈:界面的一整块要画进离屏画布时({@code Layer}),先把画布手里的状态换成一份私有的,
 * 画完再换回来;自己的四边形也要往同一个状态里提交,并带上此刻的裁剪框。裁剪栈的类型是原版的包内私有类,这里按
 * {@code Object} 取,经 {@link ScissorStackAccessor} 读栈顶。
 */
@Mixin(GuiGraphics.class)
public interface GuiGraphicsAccessor {

    @Accessor("guiRenderState")
    GuiRenderState numen$state();

    @Mutable
    @Accessor("guiRenderState")
    void numen$setState(GuiRenderState state);

    @Accessor("scissorStack")
    Object numen$scissorStack();
}
