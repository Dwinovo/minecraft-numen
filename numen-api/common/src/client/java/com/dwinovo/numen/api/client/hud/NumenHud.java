package com.dwinovo.numen.api.client.hud;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

/**
 * Numen 画在 HUD 上的东西只从这里进:两个加载器的 HUD 层每帧各调一次 {@link #render},画哪几样、谁压着谁只在这里排。
 */
public final class NumenHud {

    private NumenHud() {}

    public static void render(GuiGraphics g) {
        TalkHint.render(g);
        if (!Minecraft.getInstance().options.hideGui) {
            Leaving.render(g);
            VoicePill.render(g);
        }
        NumenHudToasts.render(g);
    }
}
