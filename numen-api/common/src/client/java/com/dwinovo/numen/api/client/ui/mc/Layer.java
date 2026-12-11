package com.dwinovo.numen.api.client.ui.mc;

import com.dwinovo.numen.api.client.ui.svg.PixelGrid;
import com.dwinovo.numen.api.client.ui.svg.RoundRectRaster;
import com.dwinovo.numen.api.mixin.inject.GameRendererAccessor;
import com.dwinovo.numen.api.mixin.inject.GuiRendererAccessor;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.textures.GpuTextureView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.fog.FogRenderer;
import org.joml.Matrix3x2f;

import java.util.Map;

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
 *
 * <p>界面的绘制先攒进 {@code GuiGraphicsExtractor} 的渲染状态、帧末才由游戏的渲染器统一画,所以"画在离屏画布上"分两步:
 * {@link #begin} 把 {@code g} 手里的渲染状态换成这一块私有的一份,调用方照常用同一个 {@code g} 画;{@link #end} 换回原来的,
 * 再让这一块自己持有的嵌套 {@code GuiRenderer} 把私有那份画进离屏画布(取画布的那一处由 {@link LayerTarget} 指过去),
 * 最后把离屏画布作为一个元素提交回原来的渲染状态。离屏画布在本帧的界面绘制时画好,游戏的渲染器到帧末才读它,
 * 下一次画它是下一帧的 {@link #begin},所以帧末读到的就是这一帧画好的。
 */
public final class Layer {

    private TextureTarget target;
    private final GuiRenderState own = new GuiRenderState();
    private GuiRenderState original;
    private GuiRenderer renderer;
    private FogRenderer fog;
    private final Quads quads = new Quads();
    private final PixelGrid grid = new PixelGrid();
    private final int[] radii = new int[4];
    private boolean open;

    /** 之后画的东西落到离屏画布上。 */
    public void begin(GuiGraphicsExtractor g) {
        RenderTarget main = Minecraft.getInstance().getMainRenderTarget();
        if (main.width <= 0 || main.height <= 0) return;   // 窗口最小化:没有可画的地方
        if (target == null) {
            target = new TextureTarget("numen_layer", main.width, main.height, true);
        } else if (target.width != main.width || target.height != main.height) {
            target.resize(main.width, main.height);
        }
        RenderSystem.getDevice().createCommandEncoder()
                .clearColorAndDepthTextures(target.getColorTexture(), 0, target.getDepthTexture(), 1.0);
        original = GuiParts.state(g);
        own.reset();
        GuiParts.setState(g, own);
        open = true;
    }

    /**
     * 把离屏画布上 {@code (x, y, w, h)} 这一块贴回屏幕(坐标是当前位姿下的绘制单位):四个角按 {@code radius} 裁圆,
     * 整块的不透明度是 {@code alpha}。这一块以外画的东西不上屏。矩形的边与圆角照画布上的形同一种归法落在物理像素上
     * (见 {@link PixelGrid}):画在它上面的那圈面板描边才与裁出来的角对得上。
     */
    public void end(GuiGraphicsExtractor g, float x, float y, float w, float h, float radius, float alpha) {
        if (!open) return;
        Matrix3x2f pose = new Matrix3x2f(g.pose());
        float unit = VectorTextures.unit();
        float k = (float) Minecraft.getInstance().getWindow().getGuiScale();
        grid.pose((double) pose.m00() * k, (double) pose.m11() * k, (double) pose.m20() * k, (double) pose.m21() * k,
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
        // 矩形内的不透明度写成 1:里面叠加的半透明层按原版的混合方式会把画布的不透明度写乱,而这一块本来就铺满了不透明的底
        VectorTextures.Baked solid = VectorTextures.slice(1, 0);
        float mid = (RoundRectRaster.PAD + 1 + 0.5f) / solid.side();
        quads.begin(g, textureOf(solid), samplerOf(solid), 0xFFFFFFFF, Quads.ALPHA_ONLY);
        quads.rect(x, y, x + w, y + h, mid, mid, mid, mid);
        quads.end();
        // 四个角的外面擦掉:颜色与不透明度都乘上"不在圆角外"的那一份
        RoundRectRaster.cornerPixels(wPx, hPx, radius * unit, radius * unit, radius * unit, radius * unit, radii);
        int r = radii[0];
        if (r >= 1) {
            VectorTextures.Baked cut = VectorTextures.cutout(r);
            float side = cut.side(), pad = RoundRectRaster.PAD, c = r / unit;
            float lo0 = pad / side, lo1 = (pad + r) / side, hi0 = (pad + r + 1) / side, hi1 = (pad + 2 * r + 1) / side;
            quads.begin(g, textureOf(cut), samplerOf(cut), 0xFFFFFFFF, Quads.ERASE);
            quads.rect(x, y, x + c, y + c, lo0, lo0, lo1, lo1);
            quads.rect(x + w - c, y, x + w, y + c, hi0, lo0, hi1, lo1);
            quads.rect(x + w - c, y + h - c, x + w, y + h, hi0, hi0, hi1, hi1);
            quads.rect(x, y + h - c, x + c, y + h, lo0, hi0, lo1, hi1);
            quads.end();
        }
        paintOwn();
        GuiParts.setState(g, original);
        open = false;
        // 贴回屏幕:画布上的颜色已经乘过不透明度,整块再乘 alpha
        float sx = pose.m00() * k / target.width, tx = pose.m20() * k / target.width;
        float sy = pose.m11() * k / target.height, ty = pose.m21() * k / target.height;
        float u0 = x * sx + tx, u1 = (x + w) * sx + tx;
        float v0 = 1f - (y * sy + ty), v1 = 1f - ((y + h) * sy + ty);
        int a = Math.round(255 * Math.max(0f, Math.min(1f, alpha)));
        quads.begin(g, target.getColorTextureView(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST), a << 24 | a << 16 | a << 8 | a, Quads.PREMULTIPLIED);
        quads.rect(x, y, x + w, y + h, u0, v0, u1, v1);
        quads.end();
    }

    /** 这一块私有的渲染状态画进离屏画布:嵌套的渲染器与游戏的那一个共用画中画渲染器(面板里的实体预览)。 */
    private void paintOwn() {
        if (renderer == null) {
            fog = new FogRenderer();
            // 提交节点的存放处与特性渲染器借游戏的:画中画(物品、实体、皮肤预览)提交的节点在同一处收、同一处画
            GameRenderer game = Minecraft.getInstance().gameRenderer;
            renderer = new GuiRenderer(own, Minecraft.getInstance().renderBuffers().bufferSource(),
                    game.getSubmitNodeStorage(), game.getFeatureRenderDispatcher(), java.util.List.of());
        }
        GuiRenderer main = ((GameRendererAccessor) Minecraft.getInstance().gameRenderer).numen$guiRenderer();
        ((GuiRendererAccessor) renderer).numen$setPictureInPictureRenderers(
                ((GuiRendererAccessor) main).numen$pictureInPictureRenderers());
        LayerTarget.set(target);
        try {
            renderer.render(fog.getBuffer(FogRenderer.FogMode.NONE));
            renderer.endFrame();
        } finally {
            LayerTarget.set(null);
        }
    }

    private static GpuTextureView textureOf(VectorTextures.Baked baked) {
        return Minecraft.getInstance().getTextureManager().getTexture(baked.texture()).getTextureView();
    }

    private static GpuSampler samplerOf(VectorTextures.Baked baked) {
        return Minecraft.getInstance().getTextureManager().getTexture(baked.texture()).getSampler();
    }

    /** 画到一半出了错:画布上的东西不要了,之后画的回到屏幕上。 */
    public void cancel(GuiGraphicsExtractor g) {
        if (!open) return;
        GuiParts.setState(g, original);
        own.reset();
        open = false;
    }

    /** 放掉离屏画布与嵌套的渲染器(屏幕关了)。画中画渲染器是游戏那一个的,先摘下来,不跟着嵌套渲染器一起关。 */
    public void release() {
        if (renderer != null) {
            ((GuiRendererAccessor) renderer).numen$setPictureInPictureRenderers(Map.of());
            renderer.close();
            fog.close();
            renderer = null;
            fog = null;
        }
        if (target != null) {
            target.destroyBuffers();
            target = null;
        }
    }
}
