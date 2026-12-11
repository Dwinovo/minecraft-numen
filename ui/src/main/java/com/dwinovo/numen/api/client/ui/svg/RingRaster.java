package com.dwinovo.numen.api.client.ui.svg;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Arc2D;
import java.awt.geom.Area;
import java.awt.geom.Ellipse2D;
import java.awt.image.BufferedImage;

/**
 * 圆环上一段的贴图:按物理像素烘好的白色透明度图,画的时候着色、绕圆心转到它该在的方向。
 *
 * <p>布局:圆心在贴图正中,外半径 {@code outer} 像素,四周再留 {@link #PAD} 像素的空——这一段多半是转着画的,
 * 线性采样在贴图边缘读到的得是透明。所以边长是 {@code 2 * outer + 2 * PAD}。这一段从正右方(0°)起、顺时针张 {@code sweep} 度
 * (屏幕上 y 朝下,90° 是正下方);张满 360° 是整圈,内半径为 0 是实心的扇或圆。
 */
public final class RingRaster {

    /** 四周留空的宽度(像素)。 */
    public static final int PAD = 1;

    private RingRaster() {}

    /** 贴图边长。 */
    public static int side(int outer) {
        return 2 * outer + 2 * PAD;
    }

    /**
     * @param inner 内半径(物理像素,0 = 实心)
     * @param outer 外半径(物理像素,至少 1,比内半径大)
     * @param sweep 张角(度),大于 0;360 及以上是整圈
     * @return {@code side(outer)²} 个非预乘 ARGB 像素,行优先,RGB 全白(含全透明的像素)
     */
    public static int[] bake(int inner, int outer, float sweep) {
        if (outer < 1) throw new IllegalArgumentException("outer radius must be at least 1: " + outer);
        if (inner < 0 || inner >= outer) throw new IllegalArgumentException("inner radius must be in [0, outer): " + inner);
        if (!(sweep > 0f)) throw new IllegalArgumentException("sweep must be positive: " + sweep);
        int side = side(outer);
        double c = side / 2.0;
        BufferedImage img = new BufferedImage(side, side, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            g.setColor(Color.WHITE);
            Area shape = sweep >= 360f
                    ? new Area(new Ellipse2D.Double(c - outer, c - outer, 2.0 * outer, 2.0 * outer))
                    // Java2D 的角度逆时针为正(90° 朝上):顺时针张开就是负的张角
                    : new Area(new Arc2D.Double(c - outer, c - outer, 2.0 * outer, 2.0 * outer, 0, -sweep, Arc2D.PIE));
            if (inner > 0) shape.subtract(new Area(new Ellipse2D.Double(c - inner, c - inner, 2.0 * inner, 2.0 * inner)));
            g.fill(shape);
        } finally {
            g.dispose();
        }
        int[] out = img.getRGB(0, 0, side, side, null, 0, side);
        // 透明的像素颜色也是白:线性采样在透明与不透明之间取中间值,颜色不是白就会在边上混进一圈黑
        for (int i = 0; i < out.length; i++) out[i] |= 0x00FFFFFF;
        return out;
    }
}
