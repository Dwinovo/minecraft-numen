package com.dwinovo.numen.api.client.screen;

import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.NumenStyle;
import com.dwinovo.numen.api.client.ui.NumenTheme;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;

/**
 * 悬停提示,照原型的 {@code .tipb}:一小块不透明的面(面板色、一圈发丝线),第一行是正文色的名字,后面几行是次级色的说明;
 * 太长就折行。挂在指针右下,出了屏幕就挪回来。行自己带颜色的(出错的红字)照它自己的颜色。
 */
public final class HoverTip {

    private static final int MAX_W = 170;
    private static final int PAD_X = 7;
    private static final int PAD_TOP = 4;
    private static final int PAD_BOTTOM = 5;
    private static final int LINE_H = 10;
    /** 提示离指针多远。 */
    private static final int DX = 8;
    private static final int DY = 10;

    private HoverTip() {}

    /** @param screenW,screenH 能画的范围(与指针同一套单位) */
    public static void draw(GuiGraphicsExtractor g, IDrawSurface s, NumenTheme.Colors c, Font font, List<Component> lines,
                     int mouseX, int mouseY, int screenW, int screenH) {
        List<FormattedCharSequence> rows = new ArrayList<>();
        int titleRows = 0;
        for (int i = 0; i < lines.size(); i++) {
            List<FormattedCharSequence> split = font.split(lines.get(i), MAX_W);
            if (i == 0) titleRows = split.size();
            rows.addAll(split);
        }
        if (rows.isEmpty()) return;
        int textW = 0;
        for (FormattedCharSequence row : rows) textW = Math.max(textW, font.width(row));
        int w = textW + PAD_X * 2, h = PAD_TOP + rows.size() * LINE_H + PAD_BOTTOM - 2;
        int x = Math.max(4, Math.min(mouseX + DX, screenW - w - 4));
        int y = mouseY + DY;
        if (y + h > screenH - 4) y = Math.max(4, mouseY - h - 6);
        NumenStyle.box(s, x, y, w, h, c.panelBg(), c.divider());
        for (int i = 0; i < rows.size(); i++) {
            g.text(font, rows.get(i), x + PAD_X, y + PAD_TOP + i * LINE_H, i < titleRows ? c.textPrimary() : c.textSecondary(), false);
        }
    }
}
