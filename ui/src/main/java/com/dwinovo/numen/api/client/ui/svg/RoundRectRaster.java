package com.dwinovo.numen.api.client.ui.svg;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Area;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;

/**
 * 圆角矩形的九宫格贴图:按物理像素烘好的白色透明度图,画的时候着色、拉伸中间那一行一列。
 *
 * <p>布局:四个角各 {@code radius × radius} 像素,中间各一行一列(1 像素,拉伸用),外面再包一圈 1 像素的复制边——
 * 线性采样在贴图边缘会读到隔壁,复制边让它读到的还是自己。所以边长是 {@code 2 * radius + 1 + 2 * PAD}。
 * 描边那张只有环:外沿是圆角矩形,内沿往里缩 {@code stroke} 像素,半径跟着缩。
 */
public final class RoundRectRaster {

    /** 复制边的宽度(像素)。 */
    public static final int PAD = 1;

    private RoundRectRaster() {}

    /** 贴图边长。 */
    public static int side(int radius) {
        return 2 * radius + 1 + 2 * PAD;
    }

    /**
     * 一个宽 {@code wPx}、高 {@code hPx} 的圆角矩形,四个角的半径(物理像素,可以是小数;左上、右上、右下、左下)各取多少个整像素,
     * 写进 {@code out}:角的贴图按整像素烘,所以向上取整。同一条边上两个角加起来放不下时四个先一起按比例收;取整以后又多出来的
     * 那一两个像素再从那条边上收回去——一样大的两个角一起收到边长的一半(形还是对称的),不一样大的收大的那个。
     *
     * <p>同一条边上两个角的像素数加起来不超过那条边,是画的人要靠的不变量:超了两张角图就叠在一起,叠着的那一道画了两遍,
     * 半透明的颜色在那里深一条(药丸与圆正是两个角恰好占满一条边的形)。
     */
    public static void cornerPixels(float wPx, float hPx, float topLeft, float topRight, float bottomRight, float bottomLeft,
                                    int[] out) {
        float fit = Math.min(1f, Math.min(
                Math.min(hPx / Math.max(1e-6f, topLeft + bottomLeft), hPx / Math.max(1e-6f, topRight + bottomRight)),
                Math.min(wPx / Math.max(1e-6f, topLeft + topRight), wPx / Math.max(1e-6f, bottomLeft + bottomRight))));
        out[0] = (int) Math.ceil(topLeft * fit - 1e-4);
        out[1] = (int) Math.ceil(topRight * fit - 1e-4);
        out[2] = (int) Math.ceil(bottomRight * fit - 1e-4);
        out[3] = (int) Math.ceil(bottomLeft * fit - 1e-4);
        fitEdge(out, 0, 1, wPx);
        fitEdge(out, 3, 2, wPx);
        fitEdge(out, 0, 3, hPx);
        fitEdge(out, 1, 2, hPx);
    }

    /** 长 {@code edge} 像素的一条边上的两个角({@code a}、{@code b})加起来超了就收到放得下。 */
    private static void fitEdge(int[] radii, int a, int b, float edge) {
        int over = (int) Math.ceil(radii[a] + radii[b] - edge - 1e-4);
        if (over <= 0) return;
        if (radii[a] == radii[b]) {
            radii[a] = radii[b] = (int) Math.floor(edge / 2f + 1e-4);
        } else if (radii[a] > radii[b]) {
            radii[a] = Math.max(0, radii[a] - over);
        } else {
            radii[b] = Math.max(0, radii[b] - over);
        }
    }

    /**
     * @param radius 圆角半径(物理像素,至少 1)
     * @param stroke 0 = 实心;大于 0 = 只有这么宽的环(物理像素)
     * @return {@code side(radius)²} 个非预乘 ARGB 像素,行优先,RGB 全白(含全透明的像素)
     */
    public static int[] bake(int radius, int stroke) {
        if (radius < 1) throw new IllegalArgumentException("radius must be at least 1: " + radius);
        if (stroke < 0) throw new IllegalArgumentException("stroke must not be negative: " + stroke);
        int inner = 2 * radius + 1;
        int side = side(radius);
        BufferedImage img = new BufferedImage(inner, inner, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            g.setColor(Color.WHITE);
            Area shape = new Area(new RoundRectangle2D.Double(0, 0, inner, inner, 2.0 * radius, 2.0 * radius));
            if (stroke > 0) {
                double in = Math.min(stroke, radius + 0.5);
                double w = inner - 2 * in;
                if (w > 0) {
                    double r = Math.max(0, radius - in);
                    shape.subtract(new Area(new RoundRectangle2D.Double(in, in, w, w, 2 * r, 2 * r)));
                }
            }
            g.fill(shape);
        } finally {
            g.dispose();
        }
        int[] core = img.getRGB(0, 0, inner, inner, null, 0, inner);
        int[] out = new int[side * side];
        for (int y = 0; y < side; y++) {
            int sy = Math.min(inner - 1, Math.max(0, y - PAD));
            for (int x = 0; x < side; x++) {
                int sx = Math.min(inner - 1, Math.max(0, x - PAD));
                // 透明的像素颜色也是白:线性采样在透明与不透明之间取中间值,颜色不是白就会在边上混进一圈黑
                out[y * side + x] = core[sy * inner + sx] | 0x00FFFFFF;
            }
        }
        return out;
    }

    /**
     * 实心圆角九宫格的反面:圆角以外是实的、以内是空的,布局与 {@link #bake} 相同。一整块东西按圆角矩形裁边时,
     * 拿它把四个角外面那一点擦掉。
     *
     * @return {@code side(radius)²} 个非预乘 ARGB 像素,行优先,RGB 全白
     */
    public static int[] bakeCutout(int radius) {
        int[] out = bake(radius, 0);
        for (int i = 0; i < out.length; i++) {
            out[i] = (255 - (out[i] >>> 24)) << 24 | 0x00FFFFFF;
        }
        return out;
    }
}
