package com.dwinovo.numen.api.client.ui.mc;

import com.dwinovo.numen.api.Constants;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.BlendFactor;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.texture.TextureHandle;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.renderer.pipeline.RenderPipelines;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import net.minecraft.resources.Identifier;
import org.joml.Matrix3x2f;

import java.util.Arrays;
import java.util.Optional;

/**
 * 一批带贴图、着色的四边形,作为一个元素交给 {@code GuiGraphicsExtractor} 的渲染状态:圆角矩形的几块、立方体头的几个面都是一批。
 * 元素带着提交那一刻的位姿与裁剪框,帧末由游戏的 {@code GuiRenderer} 与其余元素一起按层序画出来,所以与文字、精灵的先后
 * 与原版一致。顶点坐标是位姿之前的绘制单位。
 *
 * <p>一个画布只有一份,批与批依次来({@link #begin} 到 {@link #end} 之间不嵌套)。
 */
final class Quads {

    /** 原版 gui_textured 的着色器、顶点格式与混合,只在不剔背面这一点上不同:立方体头的面朝向由位姿决定。 */
    private static RenderPipeline.Builder base(String name) {
        return RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
                .withLocation(Identifier.fromNamespaceAndPath(Constants.MOD_ID, "pipeline/" + name))
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withVertexShader("core/position_tex_color")
                .withFragmentShader("core/position_tex_color")
                .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
                .withCull(false)
                .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
                .withPrimitiveTopology(PrimitiveTopology.QUADS);
    }

    /** 普通的盖上去:源的不透明度做权重。 */
    static final GuiPipeline OVER = GuiPipeline.of(() -> base("quads_over")
            .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT)).build());

    /** 颜色已经乘过不透明度的贴上去:{@link Layer} 把离屏画布贴回屏幕。 */
    static final GuiPipeline PREMULTIPLIED = GuiPipeline.of(() -> base("quads_premultiplied")
            .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA)).build());

    /** 只写不透明度、直接覆盖:{@link Layer} 把矩形内的不透明度写成 1。 */
    static final GuiPipeline ALPHA_ONLY = GuiPipeline.of(() -> base("quads_alpha_only")
            .withColorTargetState(new ColorTargetState(Optional.of(new BlendFunction(BlendFactor.ONE, BlendFactor.ZERO)),
                    ColorTargetState.WRITE_ALPHA)).build());

    /** 颜色与不透明度一起乘上"没被擦掉"的那一份:{@link Layer} 擦掉四个圆角的外面。 */
    static final GuiPipeline ERASE = GuiPipeline.of(() -> base("quads_erase")
            .withColorTargetState(new ColorTargetState(new BlendFunction(BlendFactor.ZERO, BlendFactor.ONE_MINUS_SRC_ALPHA))).build());

    private GuiGraphicsExtractor g;
    private Matrix3x2f pose;
    private ScreenRectangle scissor;
    private GpuTextureView texture;
    private GpuSampler sampler;
    private GuiPipeline pipeline;
    private int argb;
    private float[] xy = new float[64];
    private float[] uv = new float[64];
    private int count;

    /**
     * 开一批:位姿与裁剪框取调用时 {@code g} 的,{@code texture} 是这一批共用的贴图,{@code argb} 是这一批共用的颜色。
     * 颜色写在顶点上,原版 gui_textured 的着色器只丢弃全透明的像素,叠加层(4%~9% 的底、发丝线)照样画得出来。
     */
    void begin(GuiGraphicsExtractor g, Identifier texture, int argb) {
        TextureHandle loaded = Minecraft.getInstance().getTextureManager().getTexture(texture);
        begin(g, loaded.textureView(), loaded.sampler(), argb, OVER);
    }

    /** 同上,贴图是一张现成的 GPU 贴图(离屏画布的颜色面)与它的采样方式,混合方式自选。 */
    void begin(GuiGraphicsExtractor g, GpuTextureView texture, GpuSampler sampler, int argb, GuiPipeline pipeline) {
        this.g = g;
        this.pose = new Matrix3x2f(g.pose());
        this.scissor = GuiParts.scissor(g);
        this.texture = texture;
        this.sampler = sampler;
        this.pipeline = pipeline;
        this.argb = UiAlpha.apply(argb);
        this.count = 0;
    }

    /** 水平竖直的矩形:{@code (x0, y0)} 到 {@code (x1, y1)},贴图坐标 {@code (u0, v0)} 到 {@code (u1, v1)}。 */
    void rect(float x0, float y0, float x1, float y1, float u0, float v0, float u1, float v1) {
        int at = grow();
        xy[at] = x0; xy[at + 1] = y1; xy[at + 2] = x1; xy[at + 3] = y1;
        xy[at + 4] = x1; xy[at + 5] = y0; xy[at + 6] = x0; xy[at + 7] = y0;
        uv[at] = u0; uv[at + 1] = v1; uv[at + 2] = u1; uv[at + 3] = v1;
        uv[at + 4] = u1; uv[at + 5] = v0; uv[at + 6] = u0; uv[at + 7] = v0;
    }

    /** 任意四边形:四个角依次是左下、右下、右上、左上,贴图坐标同序。 */
    void quad(float[] xyIn, int xyAt, float[] uvIn, int uvAt) {
        int at = grow();
        System.arraycopy(xyIn, xyAt, xy, at, 8);
        System.arraycopy(uvIn, uvAt, uv, at, 8);
    }

    private int grow() {
        int at = count * 8;
        if (at + 8 > xy.length) {
            xy = Arrays.copyOf(xy, xy.length * 2);
            uv = Arrays.copyOf(uv, uv.length * 2);
        }
        count++;
        return at;
    }

    /** 把这一批作为一个元素提交;之后由游戏的渲染器按层序画。批里没有四边形就什么也不提交。 */
    void end() {
        if (count == 0) return;
        GuiParts.state(g).addGuiElement(
                new Batch(pipeline, TextureSetup.singleTexture(texture, sampler), pose, scissor, argb,
                        Arrays.copyOf(xy, count * 8), Arrays.copyOf(uv, count * 8)));
        g = null;
    }

    /** 一批四边形的渲染状态:帧末建顶点时位姿与颜色都是提交那一刻的。 */
    private record Batch(GuiPipeline pipeline, TextureSetup textureSetup, Matrix3x2f pose, ScreenRectangle scissorArea,
                         int argb, float[] xy, float[] uv) implements GuiElementRenderState {

        @Override
        public void buildVertices(VertexConsumer out) {
            for (int i = 0; i < xy.length; i += 2) {
                out.addVertexWith2DPose(pose, xy[i], xy[i + 1]).setUv(uv[i], uv[i + 1]).setColor(argb);
            }
        }

        /** 四边形所有顶点的外接框经位姿变到屏幕上,再与裁剪框相交:游戏据此决定哪些元素互相重叠、谁压在谁上面。 */
        @Override
        public ScreenRectangle bounds() {
            float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
            for (int i = 0; i < xy.length; i += 2) {
                minX = Math.min(minX, xy[i]);
                maxX = Math.max(maxX, xy[i]);
                minY = Math.min(minY, xy[i + 1]);
                maxY = Math.max(maxY, xy[i + 1]);
            }
            int x0 = (int) Math.floor(minX), y0 = (int) Math.floor(minY);
            ScreenRectangle local = new ScreenRectangle(x0, y0, (int) Math.ceil(maxX) - x0, (int) Math.ceil(maxY) - y0);
            ScreenRectangle onScreen = local.transformMaxBounds(pose);
            return scissorArea != null ? scissorArea.intersection(onScreen) : onScreen;
        }
    }
}
