package com.dwinovo.numen.api.mixin.inject;

import com.dwinovo.numen.api.client.screen.CrosshairCover;

import com.dwinovo.numen.api.client.ui.mc.GuiAlpha;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 开着的屏幕压在准星上、面又透得出底下时准星让开:透过面板色它会留一个影子。原版画准星的这一处(两个加载器共用)先问开着的那一屏
 * ({@link CrosshairCover#crosshairAlpha}):一成不剩就不画,剩几成就按几成画,画完把颜色还回去。
 *
 * <p>准星是反色混合画的(结果 = 准星×(1−底) + 底×(1−准星)),把它的颜色整体乘上几成,结果就在"底"与"反色"之间按几成过渡,
 * 所以这里调的是颜色的三个分量,不是透明度。
 */
@Mixin(Gui.class)
public abstract class MixinGuiCrosshair {

    /** 这一次画准星时颜色是这里调暗的,画完要还。 */
    @Unique
    private boolean numen$dimmed;

    @Inject(method = "renderCrosshair", at = @At("HEAD"), cancellable = true)
    private void numen$yieldToCover(GuiGraphics g, DeltaTracker delta, CallbackInfo ci) {
        float a = Minecraft.getInstance().screen instanceof CrosshairCover cover ? cover.crosshairAlpha() : 1f;
        if (a <= 0.01f) {
            ci.cancel();
        } else if (a < 1f) {
            // 1.21.2 起画下来的东西先攒着,等 flush 才按当时的着色器颜色画:换颜色之前先把攒着的画掉
            g.flush();
            RenderSystem.setShaderColor(a, a, a, 1f);
            numen$dimmed = true;
        }
    }

    @Inject(method = "renderCrosshair", at = @At("RETURN"))
    private void numen$restoreColor(GuiGraphics g, DeltaTracker delta, CallbackInfo ci) {
        if (numen$dimmed) {
            numen$dimmed = false;
            GuiAlpha.set(g, 1f);
        }
    }
}
