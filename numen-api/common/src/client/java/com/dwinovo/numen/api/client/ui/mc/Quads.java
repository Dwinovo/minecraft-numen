package com.dwinovo.numen.api.client.ui.mc;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;

/**
 * 一批带贴图、着色的四边形,一次提交:圆角矩形的几块、立方体头的几个面都是一批。与原版 {@code GuiGraphics.blit}
 * 同一条路(位置 + 贴图坐标的着色器,直接上传,画完把混合关回去),所以与原版的绘制顺序与状态自然一致。
 * 顶点坐标是位姿矩阵之前的绘制单位,z 一律为 0:压在谁上面由位姿的 z 决定。
 *
 * <p>一个画布只有一份,批与批依次来({@link #begin} 到 {@link #end} 之间不嵌套),不为每次绘制新建对象。
 */
final class Quads {

    private Matrix4f pose;
    private BufferBuilder buffer;
    /** 开批时界面上已有的着色(淡入淡出的 {@code GuiGraphics.setColor}),画完还回去。 */
    private final float[] outer = new float[4];

    /**
     * 开一批:矩阵取调用时的位姿,{@code texture} 是这一批共用的贴图,{@code argb} 是这一批共用的颜色。
     * 颜色走着色器的整体着色而不是顶点色:原版"位置、贴图、顶点色"那个着色器对最终不透明度低于 0.1 的像素直接丢弃,
     * 叠加层(4%~9% 的底、发丝线)就整个看不见;"位置、贴图"那个只丢弃全透明的。
     */
    void begin(Matrix4f pose, ResourceLocation texture, int argb) {
        RenderSystem.setShaderTexture(0, texture);
        begin(pose, argb);
    }

    /** 同上,贴图是一个现成的 GL 贴图(离屏画布的颜色面)。 */
    void begin(Matrix4f pose, int glTexture, int argb) {
        RenderSystem.setShaderTexture(0, glTexture);
        begin(pose, argb);
    }

    private void begin(Matrix4f pose, int argb) {
        this.pose = pose;
        float[] current = RenderSystem.getShaderColor();
        System.arraycopy(current, 0, outer, 0, 4);
        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        RenderSystem.setShaderColor(outer[0] * (argb >> 16 & 0xFF) / 255f, outer[1] * (argb >> 8 & 0xFF) / 255f,
                outer[2] * (argb & 0xFF) / 255f, outer[3] * (argb >>> 24) / 255f * UiAlpha.get());
        RenderSystem.enableBlend();
        this.buffer = Tesselator.getInstance().getBuilder();
        buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
    }

    /** 水平竖直的矩形:{@code (x0, y0)} 到 {@code (x1, y1)},贴图坐标 {@code (u0, v0)} 到 {@code (u1, v1)}。 */
    void rect(float x0, float y0, float x1, float y1, float u0, float v0, float u1, float v1) {
        buffer.vertex(pose, x0, y1, 0f).uv(u0, v1).endVertex();
        buffer.vertex(pose, x1, y1, 0f).uv(u1, v1).endVertex();
        buffer.vertex(pose, x1, y0, 0f).uv(u1, v0).endVertex();
        buffer.vertex(pose, x0, y0, 0f).uv(u0, v0).endVertex();
    }

    /** 任意四边形:四个角依次是左下、右下、右上、左上,贴图坐标同序。 */
    void quad(float[] xy, int xyAt, float[] uv, int uvAt) {
        for (int c = 0; c < 4; c++) {
            buffer.vertex(pose, xy[xyAt + c * 2], xy[xyAt + c * 2 + 1], 0f)
                    .uv(uv[uvAt + c * 2], uv[uvAt + c * 2 + 1]).endVertex();
        }
    }

    void end() {
        BufferUploader.drawWithShader(buffer.end());
        RenderSystem.setShaderColor(outer[0], outer[1], outer[2], outer[3]);
        RenderSystem.disableBlend();
        buffer = null;
    }
}
