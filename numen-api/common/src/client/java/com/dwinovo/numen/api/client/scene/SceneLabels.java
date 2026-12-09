package com.dwinovo.numen.api.client.scene;

import com.dwinovo.numen.api.scene.Shot;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.system.MemoryUtil;

import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.List;

/**
 * 在画好的画面上给每只实体头顶标代号(body 0015 决定 6):不画原版的名字牌,图上看到谁就能照着代号指认谁。必须在渲染线程上调用,
 * 当前绑定的是这张图的画布。
 */
final class SceneLabels {

    private SceneLabels() {}

    /** 代号的字放大到原版字号的几倍。 */
    private static final int TEXT_SCALE = 2;
    /** 代号底板的颜色:半透明的深色。 */
    private static final int PLATE_COLOUR = 0xA0000000;
    private static final int TEXT_COLOUR = 0xFFFFFFFF;
    /** 底板比字多出的边,按放大前的像素算。 */
    private static final int PLATE_PADDING = 2;
    /** 标记点在头顶上方多少格。 */
    private static final double ABOVE_HEAD = 0.3;
    /** 身体中心那一个像素比它自己更近多少格以上,才算被方块挡住;在实体自己大小的一半之外再加这么多。 */
    private static final double BLOCKED_MARGIN = 0.5;
    /** 界面的投影:照原版的写法。 */
    private static final float GUI_NEAR = 1000f;
    private static final float GUI_FAR = 21000f;
    private static final float GUI_DEPTH_SHIFT = -11000f;
    /** 画界面字用的缓冲起始大小:字很小,够用。 */
    private static final int TEXT_BUFFER_BYTES = 1536;

    /** 标完后画面里与被挡住的两张表。 */
    record Marks(List<Shot.Seen> inFrame, List<Shot.Seen> hidden) {}

    /** 一只落在画面里的实体:它的名字行、标记点在哪个像素。 */
    private record Placed(SceneEntities.Restored restored, int x, int y) {}

    /**
     * 对每只画出来的实体:头顶上方一点投到像素,落在画面外或相机背后的不标;落在画面里的再读它身体中心那个像素的深度,比它自己明显更近的
     * 算被方块挡住,不标;其余的把代号画在标记点上。
     *
     * @param projection 画这张图用的投影
     * @param view       画这张图用的模型视图(只有旋转,实体与方块的坐标都已减去相机位置)
     * @param camera     相机的位置
     * @param drawn      画出来了的实体
     */
    static Marks mark(Minecraft game, int width, int height, Matrix4f projection, Matrix4f view, Vec3 camera,
                      List<SceneEntities.Restored> drawn) {
        Matrix4f clip = new Matrix4f(projection).mul(view);
        Matrix4f inverseProjection = new Matrix4f(projection).invert();
        List<Placed> inFrame = new ArrayList<>();
        List<Shot.Seen> hidden = new ArrayList<>();
        FloatBuffer depth = MemoryUtil.memAllocFloat(1);
        try {
            for (SceneEntities.Restored one : drawn) {
                Entity entity = one.entity();
                Vec3 head = entity.position().add(0, entity.getBbHeight() + ABOVE_HEAD, 0).subtract(camera);
                int[] anchor = pixel(clip, head, width, height);
                if (anchor == null) {
                    continue;
                }
                Vec3 body = entity.position().add(0, entity.getBbHeight() / 2, 0).subtract(camera);
                int[] middle = pixel(clip, body, width, height);
                int bodyX = middle == null ? Mth.clamp(anchor[0], 0, width - 1) : middle[0];
                int bodyY = middle == null ? Mth.clamp(anchor[1] + 1, 0, height - 1) : middle[1];
                GL11.glReadPixels(bodyX, height - 1 - bodyY, 1, 1, GL11.GL_DEPTH_COMPONENT, GL11.GL_FLOAT, depth);
                double seen = eyeDistance(inverseProjection, bodyX, bodyY, width, height, depth.get(0));
                double expected = -view.transformPosition(new Vector3f((float) body.x, (float) body.y, (float) body.z)).z;
                double halfSize = Math.max(entity.getBbWidth(), entity.getBbHeight()) / 2;
                if (seen < expected - halfSize - BLOCKED_MARGIN) {
                    hidden.add(seen(one));
                } else {
                    inFrame.add(new Placed(one, anchor[0], anchor[1]));
                }
            }
        } finally {
            MemoryUtil.memFree(depth);
        }
        draw(game, width, height, inFrame);
        return new Marks(inFrame.stream().map(placed -> seen(placed.restored())).toList(), hidden);
    }

    private static Shot.Seen seen(SceneEntities.Restored one) {
        return new Shot.Seen(one.data().id(), one.data().name(), one.you());
    }

    /** 相机相对坐标里的一点落在哪个像素(原点在左上);在相机背后或画面外是 {@code null}。 */
    private static int[] pixel(Matrix4f clip, Vec3 point, int width, int height) {
        Vector4f at = clip.transform(new Vector4f((float) point.x, (float) point.y, (float) point.z, 1f));
        if (at.w <= 0f) {
            return null;
        }
        float x = at.x / at.w;
        float y = at.y / at.w;
        float z = at.z / at.w;
        if (Math.abs(x) > 1f || Math.abs(y) > 1f || Math.abs(z) > 1f) {
            return null;
        }
        return new int[] {Mth.clamp((int) ((x * 0.5f + 0.5f) * width), 0, width - 1),
                Mth.clamp((int) ((0.5f - y * 0.5f) * height), 0, height - 1)};
    }

    /** 深度缓冲里读到的值({@code 0..1})换算成离相机多少格(沿视线方向)。 */
    private static double eyeDistance(Matrix4f inverseProjection, int pixelX, int pixelY, int width, int height, float depth) {
        float ndcX = (pixelX + 0.5f) / width * 2f - 1f;
        float ndcY = 1f - (pixelY + 0.5f) / height * 2f;
        Vector4f at = inverseProjection.transform(new Vector4f(ndcX, ndcY, depth * 2f - 1f, 1f));
        return -(at.z / at.w);
    }

    /** 把代号画在画布上:界面的正交投影,字放大,垫一块半透明的深色底。深度缓冲先清掉,字不被场景挡住。 */
    private static void draw(Minecraft game, int width, int height, List<Placed> placed) {
        if (placed.isEmpty()) {
            return;
        }
        RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
        RenderSystem.setProjectionMatrix(new Matrix4f().setOrtho(0f, width, height, 0f, GUI_NEAR, GUI_FAR),
                VertexSorting.ORTHOGRAPHIC_Z);
        Matrix4fStack modelView = RenderSystem.getModelViewStack();
        modelView.pushMatrix();
        modelView.translation(0f, 0f, GUI_DEPTH_SHIFT);
        RenderSystem.applyModelViewMatrix();
        ByteBufferBuilder bytes = new ByteBufferBuilder(TEXT_BUFFER_BYTES);
        try {
            GuiGraphics graphics = new GuiGraphics(game, MultiBufferSource.immediate(bytes));
            Font font = game.font;
            for (Placed one : placed) {
                String text = text(one.restored());
                int textWidth = font.width(text);
                int plateWidth = (textWidth + 2 * PLATE_PADDING) * TEXT_SCALE;
                int plateHeight = (font.lineHeight + 2 * PLATE_PADDING) * TEXT_SCALE;
                int left = Mth.clamp(one.x() - plateWidth / 2, 0, Math.max(0, width - plateWidth));
                int top = Mth.clamp(one.y() - plateHeight, 0, Math.max(0, height - plateHeight));
                graphics.pose().pushPose();
                graphics.pose().translate(left, top, 0f);
                graphics.pose().scale(TEXT_SCALE, TEXT_SCALE, 1f);
                graphics.fill(0, 0, textWidth + 2 * PLATE_PADDING, font.lineHeight + 2 * PLATE_PADDING, PLATE_COLOUR);
                graphics.drawString(font, text, PLATE_PADDING, PLATE_PADDING, TEXT_COLOUR, false);
                graphics.pose().popPose();
            }
            graphics.flush();
        } finally {
            bytes.close();
            modelView.popMatrix();
            RenderSystem.applyModelViewMatrix();
        }
    }

    /** 标在图上的字:代号;玩家再带上名字;她自己写 {@code (you)}。 */
    private static String text(SceneEntities.Restored one) {
        if (one.you()) {
            return one.data().id() + " (you)";
        }
        return one.data().name().isBlank() ? one.data().id() : one.data().id() + " " + one.data().name();
    }
}
