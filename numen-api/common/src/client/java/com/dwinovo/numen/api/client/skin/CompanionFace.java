package com.dwinovo.numen.api.client.skin;

import com.dwinovo.numen.api.CompanionPortrait;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.resources.PlayerSkin;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 画一个同伴的头像——Numen API 里<b>唯一</b>做"用插件的还是用皮肤脸"这个判断的地方。
 *
 * <p>名册、轮盘、聊天气泡、HUD、设置页各处都调这里。判断只写一次,就不会出现某一处
 * 忘了问插件、于是同一个同伴在两个界面里长得不一样。
 *
 * @see CompanionPortrait 插件那一侧的契约
 */
public final class CompanionFace {

    /** 每颗头的动作状态只由这一个控制器持有:界面重建、换页,同一颗头接着走。 */
    private static final com.dwinovo.numen.api.client.ui.HeadMotions HEADS = new com.dwinovo.numen.api.client.ui.HeadMotions();

    private static final List<CompanionPortrait> PROVIDERS = new CopyOnWriteArrayList<>();

    private CompanionFace() {}

    /** 插件注册入口,见 {@code NumenGateway#registerPortrait}。 */
    public static void register(CompanionPortrait provider) {
        if (provider != null) PROVIDERS.add(provider);
    }

    /**
     * 画一个<b>同伴</b>的头像。有插件认领就用它的方形纹理,没有就回退到皮肤脸。
     *
     * <p>只对同伴用。主人自己的头像、皮肤库条目的预览不走这里——那些不是同伴,
     * 让改外观的插件去接管它们是错的。
     *
     * @param skin 回退用的皮肤(Numen API 一直拿得到,所以回退永远可用)
     */
    public static void draw(GuiGraphics g, UUID companion, PlayerSkin skin,
                            int x, int y, int size) {
        if (drawnByPlugin(g, companion, x, y, size)) return;
        PlayerFaceRenderer.draw(g, skin, x, y, size);
    }

    /**
     * 这一处的这颗头此刻的动作(按距上次取的时间推进一帧);{@code key} 是"哪一处的哪一位",同一处同一位用同一个键。
     */
    public static com.dwinovo.numen.api.client.ui.HeadMotion motion(Object key, boolean busy,
            com.dwinovo.numen.api.client.ui.HeadMotion.Look look, long nowMs) {
        return HEADS.step(key, busy, look, nowMs, com.dwinovo.numen.api.client.data.ClientPrefs.reducedMotion());
    }

    /**
     * 画一个同伴的立方体头:有插件认领就画它的方形纹理(不转),没有就用皮肤的头与帽子层摆成六个面,按 {@code motion} 此刻的姿态转、缩、浮;
     * 忙碌时脚下带影子。判断"插件还是皮肤"仍只在本类做。
     *
     * @param tint 整颗头的着色与透明度(不在线的发灰)
     */
    public static void drawHead(GuiGraphics g, com.dwinovo.numen.api.client.ui.IDrawSurface s, UUID companion,
                                PlayerSkin skin, com.dwinovo.numen.api.client.ui.HeadMotion motion,
                                float x, float y, float size, int tint) {
        if (drawnByPlugin(g, companion, Math.round(x), Math.round(y), Math.round(size))) return;
        com.dwinovo.numen.api.client.ui.HeadPainter.draw(s, new com.dwinovo.numen.api.client.ui.mc.McHeadSkin(skin.texture()),
                motion, x, y, size, tint);
    }

    /**
     * 给界面零件的一张脸:零件只说画在哪、多大、忙不忙、朝哪看,"插件还是皮肤"仍在本类判断。
     * 零件拿到的画布在这台客户端上就是 {@link com.dwinovo.numen.api.client.ui.mc.McDrawSurface},插件画头像要的原生画布从它取。
     */
    public static com.dwinovo.numen.api.client.ui.part.Avatar.Face face(UUID companion, PlayerSkin skin) {
        return new com.dwinovo.numen.api.client.ui.part.Avatar.Face() {
            @Override
            public void head(com.dwinovo.numen.api.client.ui.IDrawSurface s, String place, boolean busy,
                             com.dwinovo.numen.api.client.ui.HeadMotion.Look look, long nowMs, float x, float y, float size,
                             int tint) {
                drawHead(graphics(s), s, companion, skin, motion(place, busy, look, nowMs), x, y, size, tint);
            }

            @Override
            public void flat(com.dwinovo.numen.api.client.ui.IDrawSurface s, int x, int y, int size) {
                draw(graphics(s), companion, skin, x, y, size);
            }
        };
    }

    private static GuiGraphics graphics(com.dwinovo.numen.api.client.ui.IDrawSurface s) {
        return ((com.dwinovo.numen.api.client.ui.mc.McDrawSurface) s).graphics();
    }

    /** 按注册顺序问,第一个认领的胜出。 */
    private static boolean drawnByPlugin(GuiGraphics g, UUID companion, int x, int y, int size) {
        for (CompanionPortrait p : PROVIDERS) {
            try {
                if (p.draw(g, companion, x, y, size)) return true;
            } catch (RuntimeException ignored) {
                // 插件画头像出错不该把整个界面拖下水,当它没认领
            }
        }
        return false;
    }
}
