package com.dwinovo.numen.api.client.ui.svg;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;

/**
 * 把一枚 {@link SvgIcon} 栅格化成 {@code size × size} 的白色透明度图:每个像素 RGB 全白,只有 alpha 在变。
 * 白色乘任何颜色就是那个颜色,所以常态、悬停、置灰各是画的时候的一次着色,不用为每种状态各烘一张。
 * 调用方按实际物理像素边长烘,缓存按 (图标, 物理边长),界面缩放一变再烘。
 */
public final class SvgRaster {

    static {
        // 栅格化只用 java.awt 的离屏画板:不起窗口、不碰桌面工具包,与游戏自己的窗口(GLFW)互不相干
        System.setProperty("java.awt.headless", "true");
    }

    private SvgRaster() {}

    /** 返回 {@code size*size} 个非预乘的 ARGB 像素,行优先。 */
    public static int[] rasterize(SvgIcon icon, int size) {
        if (size <= 0) throw new IllegalArgumentException("size must be positive: " + size);
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.scale(size / icon.viewWidth(), size / icon.viewHeight());
            g.setColor(Color.WHITE);
            for (SvgIcon.Piece p : icon.pieces()) {
                g.setClip(p.clip());
                g.setComposite(AlphaComposite.SrcOver.derive(p.alpha()));
                if (p.fill()) g.fill(p.shape());
                if (p.strokeWidth() > 0f) {
                    g.setStroke(new BasicStroke(p.strokeWidth(), p.cap(), p.join(), 4f));
                    g.draw(p.shape());
                }
            }
        } finally {
            g.dispose();
        }
        return img.getRGB(0, 0, size, size, null, 0, size);
    }
}
