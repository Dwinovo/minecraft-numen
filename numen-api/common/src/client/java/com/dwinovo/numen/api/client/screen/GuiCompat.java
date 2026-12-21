package com.dwinovo.numen.api.client.screen;

import net.minecraft.client.gui.GuiGraphics;

/**
 * Draws icons out of the vanilla HUD atlas. This game version has no GUI sprite ids
 * ({@code GuiGraphics.blitSprite} does not exist here), and vanilla itself still draws hearts and hunger
 * shanks from that atlas by UV.
 */
public final class GuiCompat {

    private GuiCompat() {}

    /**
     * Draw one icon out of the vanilla HUD atlas by UV. Callers pass the same {@code (u, v)} the
     * vanilla HUD code uses, so the pixels are literally vanilla's: no copy of a vanilla texture is
     * shipped in this mod's assets.
     */
    public static void blitHudIcon(GuiGraphics g, int x, int y, int u, int v, int w, int h) {
        g.blit(com.dwinovo.numen.api.mixin.inject.GuiIconsAccessor.numen$iconsAtlas(), x, y, u, v, w, h);
    }
}
