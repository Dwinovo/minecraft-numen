package com.dwinovo.numen.api.client.hud;

import com.dwinovo.numen.api.client.ui.mc.NumenSpace;
import net.minecraft.client.Minecraft;

/**
 * 快捷输入与按住说话的胶囊摆在哪,照原型:水平居中,底边在快捷栏、经验条与血量上面。两样东西摆在同一处,只在这里算。
 *
 * @param cx     水平中线(Numen 的虚拟单位)
 * @param bottom 胶囊的底边(Numen 的虚拟单位)
 */
public record WorldPlace(float cx, int bottom) {

    /** 底边离屏幕底多远(游戏的界面像素)。 */
    private static final int BOTTOM = 46;

    public static WorldPlace in(NumenSpace space) {
        var window = Minecraft.getInstance().getWindow();
        return new WorldPlace((float) space.virtual(window.getGuiScaledWidth() / 2.0),
                (int) Math.round(space.virtual(window.getGuiScaledHeight() - BOTTOM)));
    }
}
