package com.dwinovo.numen.api.mixin.inject;

import java.util.Map;

import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.gui.render.pip.PictureInPictureRenderer;
import net.minecraft.client.renderer.state.gui.pip.PictureInPictureRenderState;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

/** {@code GuiRenderer} 的画中画渲染器表(实体预览、皮肤等在界面里的 3D 小件):按渲染状态的类型取各自的渲染器。 */
@Mixin(GuiRenderer.class)
public interface GuiRendererAccessor {

    @Accessor("pictureInPictureRenderers")
    Map<Class<? extends PictureInPictureRenderState>, PictureInPictureRenderer<?>> numen$pictureInPictureRenderers();

    @Mutable
    @Accessor("pictureInPictureRenderers")
    void numen$setPictureInPictureRenderers(Map<Class<? extends PictureInPictureRenderState>, PictureInPictureRenderer<?>> renderers);
}
