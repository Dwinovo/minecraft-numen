package com.dwinovo.numen.api.client.ui.mc;

import com.dwinovo.numen.api.client.ui.CubeHead;
import com.dwinovo.numen.api.client.ui.HeadPose;
import com.dwinovo.numen.api.client.ui.HeadSkin;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.svg.PixelGrid;
import com.dwinovo.numen.api.client.ui.svg.RingRaster;
import com.dwinovo.numen.api.client.ui.svg.RoundRectRaster;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

/**
 * IDrawSurface 在 Minecraft 上的实现——本类是 NumenUI 在每个版本分支上唯一需要
 * 重写的文件。保持薄:只做坐标与 API 形态的转译,不藏任何布局/状态逻辑。
 */
public final class McDrawSurface implements IDrawSurface {

    private final GuiGraphics g;
    private final Font font;
    /** 一个绘制单位占多少物理像素:矢量图标与圆角按它烘,才在物理像素上是平滑的。 */
    private final float unit;
    /** 游戏的一个界面单位占多少物理像素:位姿算出来的是游戏的界面单位,再乘它才是物理像素。 */
    private final float gamePx;
    /** 形的边往物理像素上归(见 {@link PixelGrid}):圆角矩形、方角填充、图标画之前都先过它。 */
    private final PixelGrid grid = new PixelGrid();
    private final float[] faces = new float[CubeHead.MAX_FACES * CubeHead.FLOATS_PER_FACE];
    private final Quads quads = new Quads();
    /** 四个角此刻的半径(物理像素,按 左上、右上、右下、左下)。 */
    private final int[] radii = new int[4];
    /** {@link #pushAlpha} 进栈前的系数,给 {@link #popAlpha} 还回去。 */
    private float[] alphaStack = new float[4];
    private int alphaDepth;

    /** 逃生口:屏幕层的行渲染回调偶需原生画布(皮肤脸预览等 MC 专属绘制)。 */
    public GuiGraphics graphics() { return g; }

    /** 一张画布背后的原生画布:这台客户端上零件拿到的画布就是本类。画布画不了的东西(皮肤脸、别的模组的头像)从这里取。 */
    public static GuiGraphics unwrap(IDrawSurface s) {
        return ((McDrawSurface) s).g;
    }

    /** 一个单位占多少物理像素取 {@link VectorTextures#unit()}:Numen 自己的屏幕里是它的缩放,别处是游戏的界面尺寸。 */
    public McDrawSurface(GuiGraphics g, Font font) {
        this.g = g;
        this.font = font;
        this.unit = VectorTextures.unit();
        this.gamePx = (float) net.minecraft.client.Minecraft.getInstance().getWindow().getGuiScale();
    }

    /** 把此刻的位姿交给 {@link #grid};返回此刻归不归整。 */
    private boolean onGrid() {
        org.joml.Matrix4f m = g.pose().last().pose();
        grid.pose((double) m.m00() * gamePx, (double) m.m11() * gamePx, (double) m.m30() * gamePx, (double) m.m31() * gamePx,
                m.m01() == 0f && m.m10() == 0f, unit);
        return grid.aligned();
    }

    /**
     * 原版的方角填充只收整单位:换一个位姿,让 {@code (0, 0)} 到 {@code (w, h)} 正好落在这一块归好的像素上(不归整时就是原处),
     * 调用方照这个位姿填、填完 {@code popPose}。返回假是没有可填的(归完不足一个像素),位姿没有动。
     */
    private boolean fillPose(int x, int y, int w, int h) {
        if (w <= 0 || h <= 0) return false;
        if (!onGrid()) {
            g.pose().pushPose();
            g.pose().translate(x, y, 0);
            return true;
        }
        if (!grid.rect(x, y, w, h)) return false;
        g.pose().pushPose();
        g.pose().translate(grid.left(), grid.top(), 0);
        g.pose().scale((grid.right() - grid.left()) / w, (grid.bottom() - grid.top()) / h, 1f);
        return true;
    }

    @Override
    public void fillRect(int x, int y, int w, int h, int argb) {
        if (!fillPose(x, y, w, h)) return;
        g.fill(0, 0, w, h, UiAlpha.apply(argb));
        g.pose().popPose();
    }

    @Override
    public void fillGradient(int x, int y, int w, int h, int topArgb, int bottomArgb) {
        if (!fillPose(x, y, w, h)) return;
        g.fillGradient(0, 0, w, h, UiAlpha.apply(topArgb), UiAlpha.apply(bottomArgb));
        g.pose().popPose();
    }

    @Override
    public void roundRect(float x, float y, float w, float h, float topLeft, float topRight, float bottomRight,
                          float bottomLeft, int fillArgb, int strokeArgb, float strokeWidth) {
        if (w <= 0 || h <= 0) return;
        if (onGrid()) {
            // 边先归到像素上:角的贴图一个像素对一个物理像素,弧线与直边一样实
            if (!grid.rect(x, y, w, h)) return;
            x = grid.left();
            y = grid.top();
            w = grid.right() - x;
            h = grid.bottom() - y;
            RoundRectRaster.cornerPixels(grid.widthPx(), grid.heightPx(), topLeft * unit, topRight * unit, bottomRight * unit,
                    bottomLeft * unit, radii);
        } else {
            RoundRectRaster.cornerPixels(w * unit, h * unit, topLeft * unit, topRight * unit, bottomRight * unit, bottomLeft * unit, radii);
        }
        g.flush();   // 先画的文字还攒在 GuiGraphics 的批里;我们的四边形直接上传,不先冲掉它们顺序就反了
        if ((fillArgb >>> 24) != 0) {
            shape(false, x, y, w, h, 0, fillArgb);
        }
        if ((strokeArgb >>> 24) != 0 && strokeWidth > 0) {
            shape(true, x, y, w, h, Math.max(1, Math.round(strokeWidth * unit)), strokeArgb);
        }
    }

    /**
     * 一个圆角矩形的一层(填充或描边环):四个角各从自己半径那张烘好的贴图里取那一角(一个物理像素对一个贴图像素),
     * 角与角之间的直边和里面是实心的小矩形,取同一张图里一个实心的像素。同半径的角共用一批。
     */
    private void shape(boolean ring, float x, float y, float w, float h, int strokePx, int argb) {
        boolean first = true;
        for (int i = 0; i < 4; i++) {
            int r = radii[i];
            if (r == 0 || seenBefore(i)) continue;
            VectorTextures.Baked baked = VectorTextures.slice(r, ring ? strokePx : 0);
            quads.begin(g.pose().last().pose(), baked.texture(), argb);
            for (int j = i; j < 4; j++) {
                if (radii[j] == r) corner(baked, j, r, x, y, w, h, argb);
            }
            if (first) solid(baked, r, ring, x, y, w, h, strokePx, argb);
            quads.end();
            first = false;
        }
        if (first) {
            // 四个角都是直角
            VectorTextures.Baked baked = VectorTextures.slice(1, ring ? strokePx : 0);
            quads.begin(g.pose().last().pose(), baked.texture(), argb);
            solid(baked, 1, ring, x, y, w, h, strokePx, argb);
            quads.end();
        }
    }

    private boolean seenBefore(int i) {
        for (int k = 0; k < i; k++) {
            if (radii[k] == radii[i]) return true;
        }
        return false;
    }

    /** 第 {@code corner} 个角(0 左上、1 右上、2 右下、3 左下)。 */
    private void corner(VectorTextures.Baked baked, int corner, int r, float x, float y, float w, float h, int argb) {
        float side = baked.side();
        float pad = RoundRectRaster.PAD;
        float lo0 = pad / side, lo1 = (pad + r) / side, hi0 = (pad + r + 1) / side, hi1 = (pad + 2 * r + 1) / side;
        float c = r / unit;
        switch (corner) {
            case 0 -> quads.rect(x, y, x + c, y + c, lo0, lo0, lo1, lo1);
            case 1 -> quads.rect(x + w - c, y, x + w, y + c, hi0, lo0, hi1, lo1);
            case 2 -> quads.rect(x + w - c, y + h - c, x + w, y + h, hi0, hi0, hi1, hi1);
            default -> quads.rect(x, y + h - c, x + c, y + h, lo0, hi0, lo1, hi1);
        }
    }

    /**
     * 角之间的实心部分:填充是横条切成的几段(每段左右让开该段高度上的角),描边是四条边上的细条。
     * 一个形的各块互不相叠——叠着的地方画了两遍,半透明的颜色在那里深一块。
     */
    private void solid(VectorTextures.Baked baked, int r, boolean ring, float x, float y, float w, float h, int strokePx,
                       int argb) {
        float side = baked.side();
        float cTl = radii[0] / unit, cTr = radii[1] / unit, cBr = radii[2] / unit, cBl = radii[3] / unit;
        if (!ring) {
            // 取中心那个实心像素
            float u = (RoundRectRaster.PAD + r + 0.5f) / side;
            float[] ys = {y, y + cTl, y + cTr, y + h - cBl, y + h - cBr, y + h};
            java.util.Arrays.sort(ys);
            for (int k = 0; k < ys.length - 1; k++) {
                float ya = ys[k], yb = ys[k + 1];
                if (yb - ya < 1e-4f) continue;
                float mid = (ya + yb) / 2f;
                float left = mid < y + cTl ? cTl : mid >= y + h - cBl ? cBl : 0f;
                float right = mid < y + cTr ? cTr : mid >= y + h - cBr ? cBr : 0f;
                if (x + w - right - (x + left) > 1e-4f) quads.rect(x + left, ya, x + w - right, yb, u, u, u, u);
            }
            return;
        }
        // 取最上面一行描边里中间那个像素:它是实心的
        float u = (RoundRectRaster.PAD + r + 0.5f) / side, v = (RoundRectRaster.PAD + 0.5f) / side;
        float t = Math.min(strokePx / unit, Math.min(w, h) / 2f);
        if (x + w - cTr - (x + cTl) > 1e-4f) quads.rect(x + cTl, y, x + w - cTr, y + t, u, v, u, v);
        if (x + w - cBr - (x + cBl) > 1e-4f) quads.rect(x + cBl, y + h - t, x + w - cBr, y + h, u, v, u, v);
        side(x, x + t, x, x + cTl, x, x + cBl, y, h, cTl, cBl, t, u, v);
        side(x + w - t, x + w, x + w - cTr, x + w, x + w - cBr, x + w, y, h, cTr, cBr, t, u, v);
    }

    /**
     * 描边竖着的一条:在 {@code [x0, x1]} 这一列里,从上角画到下角。上下两条横边各占 {@code t} 高、已经画到了角的外沿,
     * 所以这一条在那两段高度里只补角自己那一截宽({@code [tx0, tx1]}、{@code [bx0, bx1]};角是直角时没有这一截),别处让开它们。
     */
    private void side(float x0, float x1, float tx0, float tx1, float bx0, float bx1, float y, float h, float cTop,
                      float cBottom, float t, float u, float v) {
        float ya = y + Math.max(cTop, t), yb = y + h - Math.max(cBottom, t);
        if (yb - ya > 1e-4f) quads.rect(x0, ya, x1, yb, u, v, u, v);
        if (cTop < t && tx1 - tx0 > 1e-4f) quads.rect(tx0, y + cTop, tx1, Math.min(y + t, y + h - cBottom), u, v, u, v);
        if (cBottom < t && bx1 - bx0 > 1e-4f) quads.rect(bx0, Math.max(y + h - t, y + cTop), bx1, y + h - cBottom, u, v, u, v);
    }

    @Override
    public void ring(float cx, float cy, float inner, float outer, float startDeg, float sweepDeg, int argb) {
        if (outer <= 0f || sweepDeg <= 0f || (argb >>> 24) == 0) return;
        int outerPx = Math.max(1, PixelGrid.span(outer * unit));
        int innerPx = Math.max(0, Math.min(outerPx - 1, PixelGrid.span(inner * unit)));
        boolean full = sweepDeg >= 360f;
        // 贴图是外半径 outerPx 个像素的圆,四周再留一圈空:画成的方块也往外多出这一圈
        float half = (outerPx + RingRaster.PAD) / unit;
        float x0 = cx - half, y0 = cy - half, x1 = cx + half, y1 = cy + half;
        boolean turned = !full;
        if (turned) {
            g.pose().pushPose();
            g.pose().translate(cx, cy, 0);
            g.pose().mulPose(com.mojang.math.Axis.ZP.rotationDegrees(startDeg));
            x0 = -half;
            y0 = -half;
            x1 = half;
            y1 = half;
        } else if (onGrid()) {
            // 整圈的落在像素上:圆的边与贴图的像素对齐,弧线不发虚
            int side = RingRaster.side(outerPx);
            grid.square(cx - half, cy - half, half * 2f, side);
            x0 = grid.left();
            y0 = grid.top();
            x1 = grid.right();
            y1 = grid.bottom();
        }
        g.flush();
        VectorTextures.Baked baked = VectorTextures.ring(innerPx, outerPx, full ? 3600 : Math.max(1, Math.round(sweepDeg * 10f)));
        quads.begin(g.pose().last().pose(), baked.texture(), argb);
        quads.rect(x0, y0, x1, y1, 0f, 0f, 1f, 1f);
        quads.end();
        if (turned) g.pose().popPose();
    }

    @Override
    public void drawIcon(String icon, float x, float y, float size, int argb, float degrees) {
        int px = Math.max(1, PixelGrid.span(size * unit));
        float x0 = x, y0 = y, x1 = x + size, y1 = y + size;
        if (onGrid()) {
            // 图标按 px 个像素烘:画成正好 px 个像素见方、落在像素上,中心不动;要转的绕归好以后的中心转(转 90° 的仍然落在像素上)
            grid.square(x, y, size, px);
            x0 = grid.left();
            y0 = grid.top();
            x1 = grid.right();
            y1 = grid.bottom();
        }
        if (degrees != 0f) {
            float hw = (x1 - x0) / 2f, hh = (y1 - y0) / 2f;
            g.pose().pushPose();
            g.pose().translate(x0 + hw, y0 + hh, 0);
            g.pose().mulPose(com.mojang.math.Axis.ZP.rotationDegrees(degrees));
            x0 = -hw;
            y0 = -hh;
            x1 = hw;
            y1 = hh;
        }
        g.flush();
        VectorTextures.Baked baked = VectorTextures.icon(icon, px);
        quads.begin(g.pose().last().pose(), baked.texture(), argb);
        quads.rect(x0, y0, x1, y1, 0f, 0f, 1f, 1f);
        quads.end();
        if (degrees != 0f) g.pose().popPose();
    }

    @Override
    public void drawHead(HeadSkin skin, float x, float y, float size, HeadPose pose, int argb) {
        g.flush();
        var texture = ((McHeadSkin) skin).texture();
        // 先头、后帽子层:帽子层外扩一圈,同一个面上盖在头上
        layer(texture, pose, x, y, size, false, argb);
        layer(texture, pose, x, y, size, true, argb);
    }

    private void layer(net.minecraft.resources.ResourceLocation texture, HeadPose pose, float x, float y, float size,
                       boolean hat, int argb) {
        int n = CubeHead.faces(pose, x, y, size, hat, faces);
        if (n == 0) return;
        quads.begin(g.pose().last().pose(), texture, argb);
        for (int i = 0; i < n; i++) {
            int at = i * CubeHead.FLOATS_PER_FACE;
            quads.quad(faces, at, faces, at + 8);
        }
        quads.end();
    }

    @Override
    public void drawText(String text, int x, int y, int argb, boolean shadow) {
        int color = UiAlpha.apply(argb);
        // 淡到这么淡的字不落笔:原版字体把接近 0 的不透明度当不透明画,成组淡入的头几帧字会突然变实
        if (!UiAlpha.textVisible(color)) return;
        g.drawString(font, text, x, y, color, shadow);
    }

    @Override
    public int textWidth(String text) {
        return font.width(text);
    }

    @Override
    public int lineHeight() {
        return font.lineHeight + 2;
    }

    @Override
    public void pushPose() {
        g.pose().pushPose();
    }

    @Override
    public void translate(float dx, float dy) {
        g.pose().translate(dx, dy, 0);
    }

    @Override
    public void scale(float k) {
        g.pose().scale(k, k, 1f);
    }

    @Override
    public void popPose() {
        g.pose().popPose();
    }

    @Override
    public void pushAlpha(float factor) {
        if (alphaDepth == alphaStack.length) alphaStack = java.util.Arrays.copyOf(alphaStack, alphaDepth * 2);
        alphaStack[alphaDepth++] = UiAlpha.push(factor);
    }

    @Override
    public void popAlpha() {
        UiAlpha.pop(alphaStack[--alphaDepth]);
    }

    @Override
    public float hairline() {
        return 1f / unit;
    }

    @Override
    public void pushScissor(int x, int y, int w, int h) {
        Scissors.enable(g, x, y, x + w, y + h);
    }

    @Override
    public void popScissor() {
        g.disableScissor();
    }
}
