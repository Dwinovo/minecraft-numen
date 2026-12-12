package com.dwinovo.numen.api.mixin.inject;

import com.dwinovo.numen.api.client.render.OutputTarget;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.vertex.MeshData;
import net.minecraft.client.renderer.RenderType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 离屏画着({@link OutputTarget})时,原版的绘制(字、色块、物品、区块层、实体)改画进那张离屏画布。每种绘制类型开画前
 * 绑自己的画布、有的画完再把主画布绑回来,所以在这两处之后各把离屏的那张绑回去:一处在上传网格之前,一处在画完之后
 * (紧跟着的是我们自己直接画的四边形)。
 */
@Mixin(RenderType.class)
public abstract class MixinRenderType {

    @Inject(method = "draw", at = {
            @At(value = "INVOKE",
                    target = "Lcom/mojang/blaze3d/vertex/BufferUploader;drawWithShader(Lcom/mojang/blaze3d/vertex/MeshData;)V"),
            @At("TAIL")})
    private void numen$offscreenTarget(MeshData mesh, CallbackInfo ci) {
        RenderTarget offscreen = OutputTarget.override();
        if (offscreen != null) {
            offscreen.bindWrite(false);
        }
    }
}
