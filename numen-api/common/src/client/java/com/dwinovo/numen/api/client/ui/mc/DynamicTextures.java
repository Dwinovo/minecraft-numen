package com.dwinovo.numen.api.client.ui.mc;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.resources.Identifier;

import java.util.HashMap;
import java.util.Map;

/**
 * 运行时画出来的贴图:像素上传到显存,以 {@link Identifier} 登记给游戏的贴图管理器,画的时候照名字取。游戏的外部贴图提供者
 * ({@link ExternalTextureProvider})不管显存的生死,所以这里记着每个名字背后的那一份,{@link #release} 时一起关掉。只在客户端线程用。
 */
public final class DynamicTextures {

    private static final Map<Identifier, TextureResources> LIVE = new HashMap<>();

    private DynamicTextures() {}

    /** 上传 {@code image}(之后即关闭)并以 {@code id} 登记;采样方式由 {@code sampler} 定。同名的旧贴图先放掉。 */
    public static void register(Identifier id, NativeImage image, GpuSampler sampler) {
        release(id);
        try (image) {
            TextureResources resources = TextureResources.from2dImage(id::toString, image, sampler);
            Minecraft.getInstance().getTextureManager().registerProvider(id, new ExternalTextureProvider(resources));
            LIVE.put(id, resources);
        }
    }

    /** 同上,采样用游戏贴图的默认(重复、最近邻)。 */
    public static void register(Identifier id, NativeImage image) {
        register(id, image, RenderSystem.getSamplerCache().getRepeat(FilterMode.NEAREST));
    }

    /** 从游戏的贴图管理器摘下并关掉显存;没登记过的名字什么也不做。 */
    public static void release(Identifier id) {
        TextureResources resources = LIVE.remove(id);
        if (resources != null) {
            Minecraft.getInstance().getTextureManager().release(id);
            resources.close();
        }
    }
}
