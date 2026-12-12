package com.dwinovo.numen.api.mixin.inject;

import com.dwinovo.numen.api.client.ui.mc.LayerTarget;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.blaze3d.pipeline.RenderTarget;

import net.minecraft.client.gui.render.GuiRenderer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * {@code GuiRenderer} 画元素的那一趟固定画进主画布。{@code Layer} 的嵌套渲染器画离屏画布时,{@link LayerTarget} 里
 * 有那张画布,这里换成它;没有时原样返回主画布。
 */
@Mixin(GuiRenderer.class)
public abstract class MixinGuiRenderer {

    @ModifyExpressionValue(method = "draw",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;mainRenderTarget()Lcom/mojang/blaze3d/pipeline/RenderTarget;"))
    private RenderTarget numen$target(RenderTarget main) {
        RenderTarget layer = LayerTarget.current();
        return layer != null ? layer : main;
    }
}
