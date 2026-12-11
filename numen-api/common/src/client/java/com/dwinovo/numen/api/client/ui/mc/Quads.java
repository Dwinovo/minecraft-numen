package com.dwinovo.numen.api.client.ui.mc;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.client.render.OutputTarget;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.DepthTestFunction;
import com.mojang.blaze3d.platform.DestFactor;
import com.mojang.blaze3d.platform.SourceFactor;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;

/**
 * 一批带贴图、着色的四边形,一次提交:圆角矩形的几块、立方体头的几个面都是一批。与原版 {@code RenderType.draw}
 * 同一条路(顶点上传、开一趟渲染通道、画进当前的输出画布),所以与原版的绘制顺序与状态自然一致。
 * 顶点坐标是位姿矩阵之前的绘制单位,z 一律为 0:压在谁上面由位姿的 z 决定。
 *
 * <p>一个画布只有一份,批与批依次来({@link #begin} 到 {@link #end} 之间不嵌套),不为每次绘制新建对象。
 */
final class Quads {

    /** 原版 gui_textured 的着色器、顶点格式与混合,只在不要深度这一点上不同:界面不比深度。 */
    private static RenderPipeline.Builder base(String name) {
        return RenderPipeline.builder()
                .withLocation(ResourceLocation.fromNamespaceAndPath(Constants.MOD_ID, "pipeline/" + name))
                .withUniform("ModelViewMat", UniformType.MATRIX4X4)
                .withUniform("ProjMat", UniformType.MATRIX4X4)
                .withUniform("ColorModulator", UniformType.VEC4)
                .withVertexShader("core/position_tex_color")
                .withFragmentShader("core/position_tex_color")
                .withSampler("Sampler0")
                .withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST)
                .withDepthWrite(false)
                .withCull(false)
                .withVertexFormat(DefaultVertexFormat.POSITION_TEX_COLOR, VertexFormat.Mode.QUADS);
    }

    /** 普通的盖上去:源的不透明度做权重。 */
    static final RenderPipeline OVER = base("quads_over").withBlend(BlendFunction.TRANSLUCENT).build();

    /** 颜色已经乘过不透明度的贴上去:{@link Layer} 把离屏画布贴回屏幕。 */
    static final RenderPipeline PREMULTIPLIED = base("quads_premultiplied")
            .withBlend(new BlendFunction(SourceFactor.ONE, DestFactor.ONE_MINUS_SRC_ALPHA)).build();

    /** 只写不透明度、直接覆盖:{@link Layer} 把矩形内的不透明度写成 1。 */
    static final RenderPipeline ALPHA_ONLY = base("quads_alpha_only")
            .withBlend(new BlendFunction(SourceFactor.ONE, DestFactor.ZERO))
            .withColorWrite(false, true).build();

    /** 颜色与不透明度一起乘上"没被擦掉"的那一份:{@link Layer} 擦掉四个圆角的外面。 */
    static final RenderPipeline ERASE = base("quads_erase")
            .withBlend(new BlendFunction(SourceFactor.ZERO, DestFactor.ONE_MINUS_SRC_ALPHA)).build();

    private Matrix4f pose;
    private BufferBuilder buffer;
    private GpuTexture texture;
    private RenderPipeline pipeline;
    private int argb;

    /**
     * 开一批:矩阵取调用时的位姿,{@code texture} 是这一批共用的贴图,{@code argb} 是这一批共用的颜色。
     * 颜色写在顶点上,原版 gui_textured 的着色器只丢弃全透明的像素,叠加层(4%~9% 的底、发丝线)照样画得出来。
     */
    void begin(Matrix4f pose, ResourceLocation texture, int argb) {
        begin(pose, Minecraft.getInstance().getTextureManager().getTexture(texture).getTexture(), argb, OVER);
    }

    /** 同上,贴图是一张现成的 GPU 贴图(离屏画布的颜色面),混合方式自选。 */
    void begin(Matrix4f pose, GpuTexture texture, int argb, RenderPipeline pipeline) {
        this.pose = pose;
        this.texture = texture;
        this.pipeline = pipeline;
        this.argb = UiAlpha.apply(argb);
        this.buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
    }

    /** 水平竖直的矩形:{@code (x0, y0)} 到 {@code (x1, y1)},贴图坐标 {@code (u0, v0)} 到 {@code (u1, v1)}。 */
    void rect(float x0, float y0, float x1, float y1, float u0, float v0, float u1, float v1) {
        buffer.addVertex(pose, x0, y1, 0f).setUv(u0, v1).setColor(argb);
        buffer.addVertex(pose, x1, y1, 0f).setUv(u1, v1).setColor(argb);
        buffer.addVertex(pose, x1, y0, 0f).setUv(u1, v0).setColor(argb);
        buffer.addVertex(pose, x0, y0, 0f).setUv(u0, v0).setColor(argb);
    }

    /** 任意四边形:四个角依次是左下、右下、右上、左上,贴图坐标同序。 */
    void quad(float[] xy, int xyAt, float[] uv, int uvAt) {
        for (int c = 0; c < 4; c++) {
            buffer.addVertex(pose, xy[xyAt + c * 2], xy[xyAt + c * 2 + 1], 0f)
                    .setUv(uv[uvAt + c * 2], uv[uvAt + c * 2 + 1]).setColor(argb);
        }
    }

    /** 画进 {@link OutputTarget#current()},与原版的 {@code RenderType.draw} 一样走顶点上传与一趟渲染通道。 */
    void end() {
        try (MeshData mesh = buffer.buildOrThrow()) {
            RenderTarget target = OutputTarget.current();
            GpuBuffer vertices = pipeline.getVertexFormat().uploadImmediateVertexBuffer(mesh.vertexBuffer());
            RenderSystem.AutoStorageIndexBuffer sequential = RenderSystem.getSequentialBuffer(mesh.drawState().mode());
            GpuBuffer indices = sequential.getBuffer(mesh.drawState().indexCount());
            try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                    target.getColorTexture(), OptionalInt.empty(),
                    target.useDepth ? target.getDepthTexture() : null, OptionalDouble.empty())) {
                pass.setPipeline(pipeline);
                pass.setVertexBuffer(0, vertices);
                if (RenderSystem.SCISSOR_STATE.isEnabled()) pass.enableScissor(RenderSystem.SCISSOR_STATE);
                pass.bindSampler("Sampler0", texture);
                pass.setIndexBuffer(indices, sequential.type());
                pass.drawIndexed(0, mesh.drawState().indexCount());
            }
        }
        buffer = null;
    }
}
