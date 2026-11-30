package com.dwinovo.numen.api.client.ui.widget;

import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.NumenStyle;
import com.dwinovo.numen.api.client.ui.NumenTheme;
import com.dwinovo.numen.api.client.ui.PanelPalette;

/**
 * 按钮,照原型的 {@code .btn}:钮那一档的圆角,底色说它是什么——普通(一层 s2,悬停深到 s3)、主操作(强调色底白字)、
 * 危险(出错色底白字,删除这类回不去的)。悬停走短过渡;置灰整个淡到四成。
 */
public final class Button extends Widget {

    /** GHOST = 幽灵钮(图标、行里的小字钮):平时没有底,悬停浮出一层 s1。 */
    public enum Style { NORMAL, ACCENT, DANGER, GHOST }

    private String label;
    private final Style style;
    private final Runnable onClick;
    private String icon;
    private int iconSize = 10;
    private String tooltip;

    public Button(String label, Style style, Runnable onClick) {
        this.label = label;
        this.style = style;
        this.onClick = onClick;
    }

    public void setLabel(String label) { this.label = label; }

    public String label() { return label; }

    /** 图标钮:矢量图标 {@code name}(见 {@link IDrawSurface#drawIcon})居中替代文字(label 退为无障碍/tooltip 文案)。 */
    public Button icon(int size, String name) {
        this.iconSize = size;
        this.icon = name;
        return this;
    }

    /** 悬停提示(宿主取走自行绘制——tooltip 的定位与样式是宿主的事)。 */
    public Button tooltip(String text) {
        this.tooltip = text;
        return this;
    }

    public String tooltip() { return tooltip; }

    /** 悬停进度(0~1,HOVER_MS 走满)——指针反馈短过渡,不瞬时硬切。 */
    private float hoverT;
    private long lastMs = -1;

    @Override
    public void render(IDrawSurface s, NumenTheme.Colors c, int mouseX, int mouseY, long nowMs) {
        boolean hovered = enabled && contains(mouseX, mouseY);
        long dt = lastMs < 0 ? 1000 : nowMs - lastMs;
        lastMs = nowMs;
        hoverT = NumenStyle.hoverStep(hoverT, hovered, dt);
        float t = enabled ? hoverT : 0f;
        int bg = switch (style) {
            case NORMAL -> NumenStyle.mixColor(c.hover(), c.divider(), t);
            case ACCENT -> NumenStyle.mixColor(c.accent(), 0xFFFFFFFF, 0.15f * t);
            case DANGER -> NumenStyle.mixColor(c.danger(), 0xFFFFFFFF, 0.15f * t);
            case GHOST -> PanelPalette.fade(c.sectionBg(), t);
        };
        int ink = switch (style) {
            case NORMAL -> c.textPrimary();
            case ACCENT, DANGER -> PanelPalette.ON_ACCENT;
            case GHOST -> NumenStyle.mixColor(c.textSecondary(), c.textPrimary(), t);
        };
        if (!enabled) s.pushAlpha(0.4f);
        s.roundRect(x, y, w, h, NumenStyle.R_BUTTON, bg, 0, 0f);
        if (icon != null) {   // 图标钮(复制、重新生成这类):图标居中替代文字
            s.drawIcon(icon, x + (w - iconSize) / 2, y + (h - iconSize) / 2, iconSize, ink);
        } else {
            // 左右各留 3px 内边距再收口:文字贴边比截断更难看
            String shown = com.dwinovo.numen.api.client.ui.TextClip.fit(s, label, w - 6);
            s.drawText(shown, x + (w - s.textWidth(shown)) / 2, y + (h - s.lineHeight()) / 2 + 1, ink, false);
        }
        if (!enabled) s.popAlpha();
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button != 0 || !contains(mx, my) || !enabled) return false;
        onClick.run();
        return true;
    }

}
