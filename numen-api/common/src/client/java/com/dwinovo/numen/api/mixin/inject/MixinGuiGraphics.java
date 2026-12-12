package com.dwinovo.numen.api.mixin.inject;

import com.dwinovo.numen.api.client.ui.mc.GuiAlpha;
import com.dwinovo.numen.api.client.ui.mc.GuiScissor;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * 把 {@link GuiAlpha} 乘进 {@code GuiGraphicsExtractor} 的三个提交口:填充、文字、贴图(精灵与整图都落在贴图那一个口上,
 * 玩家脸也是)。三处都是"带颜色的元素入队"的那一步,于是整块界面的淡入淡出不必改任何一处绘制调用。
 * 不淡的时候({@code alpha == 1})原样返回,无开销。
 *
 * <p>另外读原版裁剪栈的栈顶(栈的类型是私有的,经访问器取到),给自己的四边形带上提交那一刻的裁剪框。
 */
@Mixin(GuiGraphicsExtractor.class)
public abstract class MixinGuiGraphics implements GuiScissor {

    /** 原版的裁剪栈(类型私有,只能当 {@code Object} 拿着):第一次开裁剪时从它自己的 push 调用拿到,之后栈顶经 {@link ScissorStackAccessor} 读。 */
    @Unique
    private Object numen$scissorStack;

    @WrapOperation(method = "enableScissor",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor$ScissorStack;push(Lnet/minecraft/client/gui/navigation/ScreenRectangle;)V"))
    private void numen$scissorStack(@Coerce Object stack, ScreenRectangle rectangle, Operation<Void> push) {
        numen$scissorStack = stack;
        push.call(stack, rectangle);
    }

    @Override
    public ScreenRectangle numen$scissor() {
        return numen$scissorStack == null ? null : ((ScissorStackAccessor) numen$scissorStack).numen$peek();
    }

    @ModifyVariable(method = "innerFill", at = @At("HEAD"), argsOnly = true, ordinal = 4)
    private int numen$fillColor(int color) {
        return GuiAlpha.apply(color);
    }

    @ModifyVariable(method = "innerFill", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private Integer numen$fillColorTo(Integer color) {
        return color == null ? null : GuiAlpha.apply(color);
    }

    @ModifyVariable(method = "text(Lnet/minecraft/client/gui/Font;Lnet/minecraft/util/FormattedCharSequence;IIIZ)V",
            at = @At("HEAD"), argsOnly = true, ordinal = 2)
    private int numen$textColor(int color) {
        return GuiAlpha.apply(color);
    }

    @ModifyVariable(method = "innerBlit(Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;Lcom/mojang/renderpearl/api/textures/GpuTextureView;Lcom/mojang/renderpearl/api/textures/GpuSampler;IIIIFFFFI)V",
            at = @At("HEAD"), argsOnly = true, ordinal = 4)
    private int numen$blitColor(int color) {
        return GuiAlpha.apply(color);
    }
}
