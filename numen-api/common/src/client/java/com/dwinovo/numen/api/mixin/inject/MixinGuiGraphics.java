package com.dwinovo.numen.api.mixin.inject;

import com.dwinovo.numen.api.client.ui.mc.GuiAlpha;
import com.dwinovo.numen.api.client.ui.mc.GuiScissor;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;

import java.util.ArrayDeque;
import java.util.Deque;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * 把 {@link GuiAlpha} 乘进 {@code GuiGraphicsExtractor} 的三个提交口:填充、文字、贴图(精灵与整图都落在贴图那一个口上,
 * 玩家脸也是)。三处都是"带颜色的元素入队"的那一步,于是整块界面的淡入淡出不必改任何一处绘制调用。
 * 不淡的时候({@code alpha == 1})原样返回,无开销。
 *
 * <p>另外照原版裁剪栈的进出记下它的栈顶(原版那个栈的类型是包内私有的,读不到它本身,但开与关时它返回的矩形是公开的),
 * 给自己的四边形带上提交那一刻的裁剪框。
 */
@Mixin(GuiGraphicsExtractor.class)
public abstract class MixinGuiGraphics implements GuiScissor {

    @Unique
    private final Deque<ScreenRectangle> numen$scissors = new ArrayDeque<>();

    @ModifyExpressionValue(method = "enableScissor",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor$ScissorStack;push(Lnet/minecraft/client/gui/navigation/ScreenRectangle;)Lnet/minecraft/client/gui/navigation/ScreenRectangle;"))
    private ScreenRectangle numen$pushed(ScreenRectangle top) {
        numen$scissors.addLast(top);
        return top;
    }

    @ModifyExpressionValue(method = "disableScissor",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor$ScissorStack;pop()Lnet/minecraft/client/gui/navigation/ScreenRectangle;"))
    private ScreenRectangle numen$popped(ScreenRectangle top) {
        numen$scissors.pollLast();
        return top;
    }

    @Override
    public ScreenRectangle numen$scissor() {
        return numen$scissors.peekLast();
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

    @ModifyVariable(method = "innerBlit(Lcom/mojang/blaze3d/pipeline/RenderPipeline;Lcom/mojang/blaze3d/textures/GpuTextureView;Lcom/mojang/blaze3d/textures/GpuSampler;IIIIFFFFI)V",
            at = @At("HEAD"), argsOnly = true, ordinal = 4)
    private int numen$blitColor(int color) {
        return GuiAlpha.apply(color);
    }
}
