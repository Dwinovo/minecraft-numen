package com.dwinovo.numen.api.client.ui.mc;

import com.dwinovo.numen.api.client.render.OutputTarget;
import com.dwinovo.numen.api.client.ui.svg.PixelGrid;
import com.dwinovo.numen.api.client.ui.svg.RoundRectRaster;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import org.joml.Matrix4f;

/**
 * 一整块界面先画在自己的一张离屏画布上,再作为一个整体贴回屏幕。原型里 {@code #panel} 的三样东西都从这里来:
 * {@code overflow:hidden}(画到这块外面的不上屏)、{@code border-radius}(四个角按圆角裁掉)、{@code opacity}(整块一起淡,
 * 里面叠着的东西不互相透)。
 *
 * <p>用法:{@link #begin} 之后照常画,画的东西落在离屏画布上;{@link #end} 给出这一块的矩形、圆角与不透明度,贴回屏幕。
 * 这一块的矩形里必须先铺满不透明的底:贴回去时矩形内一律当作不透明,只有四个角的外面与整体的不透明度会透。
 * {@link #begin} 与 {@link #end} 之间出了错走 {@link #cancel},把画布还给屏幕。
 *
 * <p>离屏画布与窗口一样大,所以里面的坐标、裁剪框与直接画在屏幕上时完全相同,贴回去是一个像素对一个像素。
 */
public final class Layer {

    private TextureTarget target;
    private final Quads quads = new Quads();
    private final PixelGrid grid = new PixelGrid();
    private final int[] radii = new int[4];
    private boolean open;

    /** 之后画的东西落到离屏画布上。 */
    public void begin(GuiGraphics g) {
        // 画布尺寸问窗口,与界面排版(NumenSpace)同一个来源:两边总是同一个数,画的东西不会落到画布外面
        Window window = Minecraft.getInstance().getWindow();
        int width = window.getWidth(), height = window.getHeight();
        if (width <= 0 || height <= 0) return;   // 窗口最小化:没有可画的地方
        g.flush();
        if (target == null) {
            target = new TextureTarget(width, height, true);
        } else if (target.width != width || target.height != height) {
            target.resize(width, height);
        }
        target.setClearColor(0f, 0f, 0f, 0f);
        target.clear();
        target.bindWrite(false);
        OutputTarget.set(target);
        open = true;
    }

    /**
     * 把离屏画布上 {@code (x, y, w, h)} 这一块贴回屏幕(坐标是当前位姿下的绘制单位):四个角按 {@code radius} 裁圆,
     * 整块的不透明度是 {@code alpha}。这一块以外画的东西不上屏。矩形的边与圆角照画布上的形同一种归法落在物理像素上
     * (见 {@link PixelGrid}):画在它上面的那圈面板描边才与裁出来的角对得上。
     */
    public void end(GuiGraphics g, float x, float y, float w, float h, float radius, float alpha) {
        if (!open) return;
        g.flush();
        Matrix4f pose = g.pose().last().pose();
        float unit = VectorTextures.unit();
        float k = (float) Minecraft.getInstance().getWindow().getGuiScale();
        grid.pose((double) pose.m00() * k, (double) pose.m11() * k, (double) pose.m30() * k, (double) pose.m31() * k,
                pose.m01() == 0f && pose.m10() == 0f, unit);
        float wPx = w * unit, hPx = h * unit;
        if (grid.aligned() && grid.rect(x, y, w, h)) {
            x = grid.left();
            y = grid.top();
            w = grid.right() - x;
            h = grid.bottom() - y;
            wPx = grid.widthPx();
            hPx = grid.heightPx();
        }
        RenderSystem.disableDepthTest();
        // 矩形内的不透明度写成 1:里面叠加的半透明层按原版的混合方式会把画布的不透明度写乱,而这一块本来就铺满了不透明的底
        VectorTextures.Baked solid = VectorTextures.slice(1, 0);
        float mid = (RoundRectRaster.PAD + 1 + 0.5f) / solid.side();
        RenderSystem.colorMask(false, false, false, true);
        RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ZERO,
                GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ZERO);
        quads.begin(pose, solid.texture(), 0xFFFFFFFF);
        quads.rect(x, y, x + w, y + h, mid, mid, mid, mid);
        quads.end();
        RenderSystem.colorMask(true, true, true, true);
        // 四个角的外面擦掉:颜色与不透明度都乘上"不在圆角外"的那一份
        RoundRectRaster.cornerPixels(wPx, hPx, radius * unit, radius * unit, radius * unit, radius * unit, radii);
        int r = radii[0];
        if (r >= 1) {
            VectorTextures.Baked cut = VectorTextures.cutout(r);
            float side = cut.side(), pad = RoundRectRaster.PAD, c = r / unit;
            float lo0 = pad / side, lo1 = (pad + r) / side, hi0 = (pad + r + 1) / side, hi1 = (pad + 2 * r + 1) / side;
            RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.ZERO, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                    GlStateManager.SourceFactor.ZERO, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
            quads.begin(pose, cut.texture(), 0xFFFFFFFF);
            quads.rect(x, y, x + c, y + c, lo0, lo0, lo1, lo1);
            quads.rect(x + w - c, y, x + w, y + c, hi0, lo0, hi1, lo1);
            quads.rect(x + w - c, y + h - c, x + w, y + h, hi0, hi0, hi1, hi1);
            quads.rect(x, y + h - c, x + c, y + h, lo0, hi0, lo1, hi1);
            quads.end();
        }
        OutputTarget.set(null);
        Minecraft mc = Minecraft.getInstance();
        mc.getMainRenderTarget().bindWrite(false);
        open = false;
        // 贴回屏幕:画布上的颜色已经乘过不透明度,整块再乘 alpha
        float sx = pose.m00() * k / target.width, tx = pose.m30() * k / target.width;
        float sy = pose.m11() * k / target.height, ty = pose.m31() * k / target.height;
        float u0 = x * sx + tx, u1 = (x + w) * sx + tx;
        float v0 = 1f - (y * sy + ty), v1 = 1f - ((y + h) * sy + ty);
        int a = Math.round(255 * Math.max(0f, Math.min(1f, alpha)));
        RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
        quads.begin(pose, target.getColorTextureId(), a << 24 | a << 16 | a << 8 | a);
        quads.rect(x, y, x + w, y + h, u0, v0, u1, v1);
        quads.end();
        RenderSystem.defaultBlendFunc();
    }

    /** 画到一半出了错:画布上的东西不要了,之后画的回到屏幕上。 */
    public void cancel(GuiGraphics g) {
        if (!open) return;
        g.flush();
        OutputTarget.set(null);
        Minecraft.getInstance().getMainRenderTarget().bindWrite(false);
        open = false;
    }

    /** 放掉离屏画布(屏幕关了)。 */
    public void release() {
        if (target != null) {
            target.destroyBuffers();
            target = null;
        }
    }
}
