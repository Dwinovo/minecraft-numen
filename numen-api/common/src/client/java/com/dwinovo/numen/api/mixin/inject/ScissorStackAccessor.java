package com.dwinovo.numen.api.mixin.inject;

import net.minecraft.client.gui.navigation.ScreenRectangle;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** {@code GuiGraphics} 裁剪栈的栈顶(没有开裁剪框时是 null);栈的类型在原版里是包内私有的,所以按名字挂。 */
@Mixin(targets = "net.minecraft.client.gui.GuiGraphics$ScissorStack")
public interface ScissorStackAccessor {

    @Invoker("peek")
    ScreenRectangle numen$peek();
}
