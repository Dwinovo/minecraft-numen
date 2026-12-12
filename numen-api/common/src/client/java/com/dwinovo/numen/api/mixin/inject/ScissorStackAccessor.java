package com.dwinovo.numen.api.mixin.inject;

import net.minecraft.client.gui.navigation.ScreenRectangle;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** 原版的裁剪栈({@code GuiGraphicsExtractor.ScissorStack},私有类):栈顶那一个矩形,栈空是 {@code null}。 */
@Mixin(targets = "net.minecraft.client.gui.GuiGraphicsExtractor$ScissorStack")
public interface ScissorStackAccessor {

    @Invoker("peek")
    ScreenRectangle numen$peek();
}
