package com.dwinovo.numen.api.client.ui.mc;

import com.dwinovo.numen.api.client.ui.HeadSkin;
import net.minecraft.resources.ResourceLocation;

/** 立方体头用的皮肤:一张 64×64 标准皮肤贴图的位置。 */
public record McHeadSkin(ResourceLocation texture) implements HeadSkin {
}
