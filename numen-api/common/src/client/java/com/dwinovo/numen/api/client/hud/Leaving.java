package com.dwinovo.numen.api.client.hud;

import com.dwinovo.numen.api.client.ui.SafeUi;
import net.minecraft.client.gui.GuiGraphics;

import java.util.ArrayList;
import java.util.List;

/**
 * 屏幕关掉以后还要演完的那一下:轮盘淡掉、快捷输入收起。屏幕在关的时候把"接着画我"的一段交到这里({@link #add}),
 * HUD 每帧画它一次,演完就丢。屏幕已经关了,所以演的这段时间主人已经拿回了视角与按键。客户端主线程读写。
 */
public final class Leaving {

    /** 一件正在收起的东西。 */
    public interface Piece {
        /** 画这一帧;返回它还没演完。 */
        boolean render(GuiGraphics g, long nowMs);
    }

    private static final List<Piece> PIECES = new ArrayList<>();

    private Leaving() {}

    public static void add(Piece piece) {
        PIECES.add(piece);
    }

    static void render(GuiGraphics g) {
        if (PIECES.isEmpty()) return;
        long now = System.currentTimeMillis();
        // 画出了错的那一件当它演完了:HUD 逐帧执行,异常不外抛
        PIECES.removeIf(piece -> {
            boolean[] more = {false};
            return !SafeUi.run("leaving-piece", () -> more[0] = piece.render(g, now)) || !more[0];
        });
    }
}
