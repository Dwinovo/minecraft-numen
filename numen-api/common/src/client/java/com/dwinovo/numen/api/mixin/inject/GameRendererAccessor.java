package com.dwinovo.numen.api.mixin.inject;

import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.gui.render.GuiRenderer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** 游戏画界面用的那一个 {@code GuiRenderer}:离屏画布上的嵌套渲染器借它的画中画渲染器表。 */
@Mixin(GameRenderer.class)
public interface GameRendererAccessor {

    @Accessor("guiRenderer")
    GuiRenderer numen$guiRenderer();
}
