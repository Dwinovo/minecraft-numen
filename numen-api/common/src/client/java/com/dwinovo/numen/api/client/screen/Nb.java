package com.dwinovo.numen.api.client.screen;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;
import net.minecraft.util.FormattedCharSequence;

/**
 * Shared BlockFrame ("neobrutalist") drawing helpers for the Numen GUI.
 *
 * <p>Text is always drawn FLAT (no drop shadow) with the colour baked into the
 * {@link net.minecraft.network.chat.Style} — on this build the shadowless text path
 * ignores the colour param (renders black), and a shadow on dark text over a light
 * ground smudges. Baking into the Style gives crisp, coloured, flat text.
 */
public final class Nb {

    private Nb() {}

    /** A flat, coloured text Component (colour in the Style). */
    public static Component colored(String s, int color) {
        return Component.literal(s).withStyle(st -> st.withColor(TextColor.fromRgb(color & 0xFFFFFF)));
    }

    public static void text(GuiGraphicsExtractor g, Font font, String s, int x, int y, int color) {
        int base = base(color);
        if (!com.dwinovo.numen.api.client.ui.mc.UiAlpha.textVisible(base)) return;
        g.text(font, colored(s, color), x, y, base, false);
    }

    /** 字的基色:只管不透明度(颜色在样式里);给的颜色没写 alpha 当不透明,再乘上整块淡入淡出的系数。 */
    private static int base(int color) {
        int a = color >>> 24 == 0 ? 0xFF000000 : color & 0xFF000000;
        return com.dwinovo.numen.api.client.ui.mc.UiAlpha.apply(a | 0xFFFFFF);
    }

    public static void text(GuiGraphicsExtractor g, Font font, Component c, int x, int y, int color) {
        int base = base(color);
        if (!com.dwinovo.numen.api.client.ui.mc.UiAlpha.textVisible(base)) return;
        g.text(font, c.copy().withStyle(st -> st.withColor(TextColor.fromRgb(color & 0xFFFFFF))), x, y, base, false);
    }

    /** Shadowless split-line draw — the colour must already be baked into the sequence's Style. */
    public static void text(GuiGraphicsExtractor g, Font font, FormattedCharSequence seq, int x, int y) {
        int base = com.dwinovo.numen.api.client.ui.mc.UiAlpha.apply(0xFFFFFFFF);
        if (!com.dwinovo.numen.api.client.ui.mc.UiAlpha.textVisible(base)) return;
        g.text(font, seq, x, y, base, false);
    }

    /** 截短到 {@code maxW} 像素放得下,截了就补一个省略号;就是 {@link com.dwinovo.numen.api.client.ui.TextClip},量宽用 MC 字体。 */
    public static String clip(Font font, String s, int maxW) {
        return com.dwinovo.numen.api.client.ui.TextClip.fit(font::width, s, maxW);
    }

    /** Square thick border = four filled edge rects (no rounded corners). */
    public static void border(GuiGraphicsExtractor g, int x, int y, int w, int h, int t, int color) {
        g.fill(x, y, x + w, y + t, color);
        g.fill(x, y + h - t, x + w, y + h, color);
        g.fill(x, y, x + t, y + h, color);
        g.fill(x + w - t, y, x + w, y + h, color);
    }
}
