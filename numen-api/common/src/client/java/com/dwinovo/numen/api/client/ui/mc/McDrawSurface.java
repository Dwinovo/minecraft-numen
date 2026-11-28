package com.dwinovo.numen.api.client.ui.mc;

import com.dwinovo.numen.api.client.ui.CubeHead;
import com.dwinovo.numen.api.client.ui.HeadPose;
import com.dwinovo.numen.api.client.ui.HeadSkin;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.svg.RoundRectRaster;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

/**
 * IDrawSurface 的 1.21.1 实现——本类是 NumenUI 在每个版本分支上唯一需要
 * 重写的文件。保持薄:只做坐标与 API 形态的转译,不藏任何布局/状态逻辑。
 */
public final class McDrawSurface implements IDrawSurface {

    private final GuiGraphics g;
    private final Font font;
    /** 一个绘制单位占多少物理像素:矢量图标与圆角按它烘,才在物理像素上是平滑的。 */
    private final float unit;
    private final float[] faces = new float[CubeHead.MAX_FACES * CubeHead.FLOATS_PER_FACE];

    /** 逃生口:屏幕层的行渲染回调偶需原生画布(皮肤脸预览等 MC 专属绘制)。 */
    public GuiGraphics graphics() { return g; }

    /** 一个单位占多少物理像素取 {@link VectorTextures#unit()}:Numen 自己的屏幕里是它的缩放,别处是游戏的界面尺寸。 */
    public McDrawSurface(GuiGraphics g, Font font) {
        this.g = g;
        this.font = font;
        this.unit = VectorTextures.unit();
    }

    @Override
    public void fillRect(int x, int y, int w, int h, int argb) {
        g.fill(x, y, x + w, y + h, argb);
    }

    @Override
    public void roundRect(float x, float y, float w, float h, float radius, int fillArgb, int strokeArgb, float strokeWidth) {
        if (w <= 0 || h <= 0) return;
        float r = Math.min(radius, Math.min(w, h) / 2f);
        int radiusPx = (int) Math.ceil(r * unit - 1e-4);
        if (radiusPx == 0) {
            flat(x, y, w, h, fillArgb, strokeArgb, strokeWidth);
            return;
        }
        if ((fillArgb >>> 24) != 0) {
            slices(VectorTextures.slice(radiusPx, 0), radiusPx, x, y, w, h, fillArgb, true);
        }
        if ((strokeArgb >>> 24) != 0 && strokeWidth > 0) {
            int strokePx = Math.max(1, Math.round(strokeWidth * unit));
            slices(VectorTextures.slice(radiusPx, strokePx), radiusPx, x, y, w, h, strokeArgb, false);
        }
    }

    /** 半径为零的圆角矩形就是矩形:位置与大小可以是小数,描边是内侧一圈,发丝线(一个物理像素)也是它。 */
    private void flat(float x, float y, float w, float h, int fillArgb, int strokeArgb, float strokeWidth) {
        VectorTextures.Baked solid = VectorTextures.slice(1, 0);
        // 取 1 像素半径那张图中心的一个实心像素,四个角取同一点
        float u = (RoundRectRaster.PAD + 1 + 0.5f) / solid.side();
        Quads q = new Quads(g.pose().last().pose(), solid.texture());
        if ((fillArgb >>> 24) != 0) q.rect(x, y, x + w, y + h, u, u, u, u, fillArgb);
        if ((strokeArgb >>> 24) != 0 && strokeWidth > 0) {
            float t = Math.min(Math.max(strokeWidth, 1f / unit), Math.min(w, h) / 2f);
            q.rect(x, y, x + w, y + t, u, u, u, u, strokeArgb);
            q.rect(x, y + h - t, x + w, y + h, u, u, u, u, strokeArgb);
            q.rect(x, y + t, x + t, y + h - t, u, u, u, u, strokeArgb);
            q.rect(x + w - t, y + t, x + w, y + h - t, u, u, u, u, strokeArgb);
        }
        q.draw();
    }

    /** 九宫格:四个角原样贴(一个物理像素对一个贴图像素),四条边与中间拉伸那一行一列。 */
    private void slices(VectorTextures.Baked baked, int radiusPx, float x, float y, float w, float h, int argb,
                        boolean center) {
        float side = baked.side();
        float pad = RoundRectRaster.PAD;
        float u0 = pad / side, u1 = (pad + radiusPx) / side, u2 = (pad + radiusPx + 1) / side,
                u3 = (pad + 2 * radiusPx + 1) / side;
        float cw = Math.min(radiusPx / unit, w / 2f), ch = Math.min(radiusPx / unit, h / 2f);
        float x1 = x + cw, x2 = x + w - cw, x3 = x + w;
        float y1 = y + ch, y2 = y + h - ch, y3 = y + h;
        Quads q = new Quads(g.pose().last().pose(), baked.texture());
        q.rect(x, y, x1, y1, u0, u0, u1, u1, argb);
        q.rect(x1, y, x2, y1, u1, u0, u2, u1, argb);
        q.rect(x2, y, x3, y1, u2, u0, u3, u1, argb);
        q.rect(x, y1, x1, y2, u0, u1, u1, u2, argb);
        if (center) q.rect(x1, y1, x2, y2, u1, u1, u2, u2, argb);
        q.rect(x2, y1, x3, y2, u2, u1, u3, u2, argb);
        q.rect(x, y2, x1, y3, u0, u2, u1, u3, argb);
        q.rect(x1, y2, x2, y3, u1, u2, u2, u3, argb);
        q.rect(x2, y2, x3, y3, u2, u2, u3, u3, argb);
        q.draw();
    }

    @Override
    public void drawIcon(String icon, float x, float y, int size, int argb) {
        int px = Math.max(1, Math.round(size * unit));
        VectorTextures.Baked baked = VectorTextures.icon(icon, px);
        Quads q = new Quads(g.pose().last().pose(), baked.texture());
        q.rect(x, y, x + size, y + size, 0f, 0f, 1f, 1f, argb);
        q.draw();
    }

    /** 转着贴图标:绕图标中心转 {@code degrees} 度(箭头点开时转 90°、转圈、收起开关翻面),0 度与 {@link #drawIcon} 一样。 */
    public void drawIcon(String icon, float x, float y, int size, int argb, float degrees) {
        if (degrees == 0f) {
            drawIcon(icon, x, y, size, argb);
            return;
        }
        g.pose().pushPose();
        g.pose().translate(x + size / 2f, y + size / 2f, 0);
        g.pose().mulPose(com.mojang.math.Axis.ZP.rotationDegrees(degrees));
        drawIcon(icon, -size / 2f, -size / 2f, size, argb);
        g.pose().popPose();
    }

    @Override
    public void drawHead(HeadSkin skin, float x, float y, float size, HeadPose pose, int argb) {
        var texture = ((McHeadSkin) skin).texture();
        // 先头、后帽子层:帽子层外扩一圈,同一个面上盖在头上
        layer(texture, pose, x, y, size, false, argb);
        layer(texture, pose, x, y, size, true, argb);
    }

    private void layer(net.minecraft.resources.ResourceLocation texture, HeadPose pose, float x, float y, float size,
                       boolean hat, int argb) {
        int n = CubeHead.faces(pose, x, y, size, hat, faces);
        if (n == 0) return;
        Quads q = new Quads(g.pose().last().pose(), texture);
        for (int i = 0; i < n; i++) {
            int at = i * CubeHead.FLOATS_PER_FACE;
            q.quad(faces, at, faces, at + 8, argb);
        }
        q.draw();
    }

    @Override
    public void drawText(String text, int x, int y, int argb, boolean shadow) {
        g.drawString(font, text, x, y, argb, shadow);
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
    public void pushScissor(int x, int y, int w, int h) {
        g.enableScissor(x, y, x + w, y + h);
    }

    @Override
    public void popScissor() {
        g.disableScissor();
    }
}
