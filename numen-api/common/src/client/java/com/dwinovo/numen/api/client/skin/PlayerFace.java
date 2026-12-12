package com.dwinovo.numen.api.client.skin;

import com.dwinovo.numen.api.client.ui.HeadMotion;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.mc.McDrawSurface;
import com.dwinovo.numen.api.client.ui.part.Avatar;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.world.entity.player.PlayerSkin;

/**
 * 给界面零件的一张人的脸(玩家的皮肤脸):她的另一位主人在对话里说话时用。人不是同伴,改同伴外观的模组不接管这张脸,
 * 所以它不走 {@link CompanionFace};人也没有立体的头,要头的地方画的也是这张平面的脸。
 */
public final class PlayerFace {

    private PlayerFace() {}

    public static Avatar.Face of(PlayerSkin skin) {
        return new Avatar.Face() {
            @Override
            public void head(IDrawSurface s, String place, boolean busy, HeadMotion.Look look, long nowMs, float x, float y,
                             float size, int tint) {
                flat(s, Math.round(x), Math.round(y), Math.round(size));
            }

            @Override
            public void flat(IDrawSurface s, int x, int y, int size) {
                PlayerFaceExtractor.extractRenderState(McDrawSurface.unwrap(s), skin, x, y, size);
            }
        };
    }
}
