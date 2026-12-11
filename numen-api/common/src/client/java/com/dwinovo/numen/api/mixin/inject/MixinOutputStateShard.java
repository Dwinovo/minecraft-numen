package com.dwinovo.numen.api.mixin.inject;

import com.dwinovo.numen.api.client.render.OutputTarget;
import com.mojang.blaze3d.pipeline.RenderTarget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 离屏画着({@link OutputTarget})时,原版的绘制(字、色块、物品、区块层)改画进那张离屏画布。原版没有"当前画布"这个全局状态,
 * 每次绘制都问自己的输出状态要画布,所以在这一个口子上换。
 */
@Mixin(targets = "net.minecraft.client.renderer.RenderStateShard$OutputStateShard")
public abstract class MixinOutputStateShard {

    @Inject(method = "getRenderTarget", at = @At("RETURN"), cancellable = true)
    private void numen$layerTarget(CallbackInfoReturnable<RenderTarget> cir) {
        RenderTarget layer = OutputTarget.override();
        if (layer != null) {
            cir.setReturnValue(layer);
        }
    }
}
