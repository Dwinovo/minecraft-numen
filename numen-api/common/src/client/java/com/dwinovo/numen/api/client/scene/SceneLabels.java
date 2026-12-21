package com.dwinovo.numen.api.client.scene;

import com.dwinovo.numen.api.scene.SceneCamera;
import com.dwinovo.numen.api.scene.Shot;
import com.mojang.blaze3d.ProjectionType;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.client.renderer.ProjectionMatrixBuffer;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.joml.Vector4f;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;

/**
 * 在画好的画面上给每只实体头顶标代号(body 0015 决定 6):不画原版的名字牌,图上看到谁就能照着代号指认谁。必须在渲染线程上调用,
 * 当前绑定的是这张图的画布。
 */
final class SceneLabels {

    private SceneLabels() {}

    /** 代号的字放大到原版字号的几倍:图高每这么多像素放大一倍,不小于 {@link #MIN_TEXT_SCALE}。图大了字跟着大,代号在图上占的比例不变。 */
    private static final int PICTURE_HEIGHT_PER_TEXT_SCALE = 400;
    private static final int MIN_TEXT_SCALE = 2;
    /** 代号底板的颜色:深色,略透一点。 */
    private static final int PLATE_COLOUR = 0xD0000000;
    private static final int TEXT_COLOUR = 0xFFFFFFFF;
    /** 底板比字多出的边,按放大前的像素算。 */
    private static final int PLATE_PADDING = 2;
    /** 标记点在头顶上方多少格。 */
    private static final double ABOVE_HEAD = 0.3;
    /** 看一只实体挡没挡住,往它身上这几处各看一眼(占身高的几成);有一处看得到就算看得到。 */
    private static final double[] SIGHTED_HEIGHTS = {0.5, 0.9, 0.1};
    /** 底板被挤开时连回标记点的那条线:白芯,两边各一道深色的边;芯的半宽与边的宽都是字的放大倍数的一半,线和字一起变粗。 */
    private static final int LEADER_COLOUR = 0xFFFFFFFF;
    private static final int LEADER_EDGE_COLOUR = 0xFF000000;
    /** 底板最多挪开几块底板的高;再远就分不清是谁的了,这只不标。 */
    private static final int MAX_SHIFT_PLATES = 3;
    /** 界面的投影:照原版的写法。 */
    private static final float GUI_NEAR = 1000f;
    private static final float GUI_FAR = 21000f;
    private static final float GUI_DEPTH_SHIFT = -11000f;

    /** 标完后的三张表:标了代号的、看得到但太挤没地方标的、被方块挡住的。 */
    record Marks(List<Shot.Seen> labelled, List<Shot.Seen> unlabelled, List<Shot.Seen> hidden) {}

    /** 一只落在画面里的实体:它的名字行、标记点在哪个像素。 */
    private record Placed(SceneEntities.Restored restored, int x, int y) {}

    /**
     * 对每只画出来的实体:头顶上方一点投到像素,落在画面外或相机背后的不标;落在画面里的,在假世界里照这张图的视线往它身上看
     * (原版"看不看得穿"的口径:玻璃看得穿),看不到的算被方块挡住,不标;其余的把代号画在标记点上,离图的中心近的先摆,
     * 挤得摆不下的不标。
     *
     * @param projection 画这张图用的投影
     * @param rotation   画这张图用的模型视图(只有旋转,实体与方块的坐标都已减去相机位置)
     * @param view       这张图的相机
     * @param level      这张图的假世界
     * @param drawn      画出来了的实体
     */
    static Marks mark(Minecraft game, TextureTarget target, Matrix4f projection, Matrix4f rotation, SceneCamera view, SceneLevel level,
                      List<SceneEntities.Restored> drawn) {
        int width = view.width();
        int height = view.height();
        Matrix4f clip = new Matrix4f(projection).mul(rotation);
        List<Placed> inFrame = new ArrayList<>();
        List<Shot.Seen> hidden = new ArrayList<>();
        for (SceneEntities.Restored one : drawn) {
            Entity entity = one.entity();
            Vec3 head = entity.position().add(0, entity.getBbHeight() + ABOVE_HEAD, 0);
            int[] anchor = pixel(clip, head.subtract(view.position()), width, height);
            if (anchor == null) {
                continue;
            }
            if (sighted(view, level, entity)) {
                inFrame.add(new Placed(one, anchor[0], anchor[1]));
            } else {
                hidden.add(seen(one));
            }
        }
        inFrame.sort(Comparator.comparingDouble(
                placed -> placed.restored().entity().getBoundingBox().getCenter().distanceToSqr(view.centre())));
        List<Placed> labelled = draw(game, target, width, height, inFrame);
        return new Marks(labelled.stream().map(placed -> seen(placed.restored())).toList(),
                inFrame.stream().filter(placed -> !labelled.contains(placed)).map(placed -> seen(placed.restored())).toList(),
                hidden);
    }

    /** 这张图的视线到得了这只实体身上的某一处。 */
    private static boolean sighted(SceneCamera view, SceneLevel level, Entity entity) {
        for (double share : SIGHTED_HEIGHTS) {
            Vec3 at = entity.position().add(0, entity.getBbHeight() * share, 0);
            ClipContext line = new ClipContext(view.sightFrom(at), at, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE,
                    CollisionContext.empty());
            if (level.clip(line).getType() == HitResult.Type.MISS) {
                return true;
            }
        }
        return false;
    }

    private static Shot.Seen seen(SceneEntities.Restored one) {
        return new Shot.Seen(one.data().id(), one.data().name(), one.you());
    }

    /** 这么高的一张图,代号的字放大几倍。 */
    private static int textScale(int height) {
        return Math.max(MIN_TEXT_SCALE, Math.round(height / (float) PICTURE_HEIGHT_PER_TEXT_SCALE));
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
        return new int[] {Math.clamp((int) ((x * 0.5f + 0.5f) * width), 0, width - 1),
                Math.clamp((int) ((0.5f - y * 0.5f) * height), 0, height - 1)};
    }

    /** 一块已经摆好的底板:左上角与宽(高都一样)、上面的字、它标的那个点在哪个像素。 */
    private record Plate(int left, int top, int width, String text, int anchorX, int anchorY) {

        boolean overlaps(int otherLeft, int otherTop, int otherWidth, int height) {
            return otherLeft < left + width && left < otherLeft + otherWidth && otherTop < top + height && top < otherTop + height;
        }
    }

    /**
     * 这块底板的上边摆在哪:想摆的地方被已摆好的占了,就整块挪开,先上后下、一次多挪一块的高,取离想摆的地方最近的空位;
     * 挪 {@value #MAX_SHIFT_PLATES} 块还没有空位是空。挤在一起的几只实体,代号一行一行叠着,每个都读得出来。
     */
    private static OptionalInt freeTop(List<Plate> taken, int left, int wanted, int plateWidth, int plateHeight, int height) {
        for (int step = 0; step <= MAX_SHIFT_PLATES; step++) {
            int up = wanted - step * plateHeight;
            if (up >= 0 && isFree(taken, left, up, plateWidth, plateHeight)) {
                return OptionalInt.of(up);
            }
            int down = wanted + step * plateHeight;
            if (down + plateHeight <= height && isFree(taken, left, down, plateWidth, plateHeight)) {
                return OptionalInt.of(down);
            }
        }
        return OptionalInt.empty();
    }

    private static boolean isFree(List<Plate> taken, int left, int top, int plateWidth, int plateHeight) {
        for (Plate plate : taken) {
            if (plate.overlaps(left, top, plateWidth, plateHeight)) {
                return false;
            }
        }
        return true;
    }

    /**
     * 把代号画在画布上:界面的正交投影,字放大,垫一块深色底。深度缓冲先清掉,字不被场景挡住。底板与连线攒成一批四边形、字一个个,
     * 都交给游戏自己的提交队列画:底板在序 0、字在序 1,连线先于底板、底板先于字,与逐块底板互不重叠的摆法一致。
     *
     * @return 标上了代号的那些
     */
    private static List<Placed> draw(Minecraft game, TextureTarget target, int width, int height, List<Placed> placed) {
        List<Placed> labelled = new ArrayList<>();
        if (placed.isEmpty()) {
            return labelled;
        }
        RenderSystem.getDevice().createCommandEncoder().clearDepthTexture(target.getDepthTexture(),
                RenderSystem.DEFAULT_DEPTH_CLEAR_VALUE);
        Matrix4fStack modelView = RenderSystem.getModelViewStack();
        modelView.pushMatrix();
        modelView.translation(0f, 0f, GUI_DEPTH_SHIFT);
        try (ProjectionMatrixBuffer projection = new ProjectionMatrixBuffer("numen_look_labels")) {
            // 深度是反向的(近处为 1):近远平面对调,与原版界面的投影同一写法
            RenderSystem.setProjectionMatrix(
                    projection.getBuffer(new Matrix4f().setOrtho(0f, width, height, 0f, GUI_FAR, GUI_NEAR,
                            RenderSystem.getDevice().getDeviceInfo().isZZeroToOne())),
                    ProjectionType.ORTHOGRAPHIC);
            Font font = game.font;
            int textScale = textScale(height);
            int plateHeight = (font.lineHeight + 2 * PLATE_PADDING) * textScale;
            List<Plate> plates = new ArrayList<>();
            for (Placed one : placed) {
                String text = text(one.restored());
                int plateWidth = (font.width(text) + 2 * PLATE_PADDING) * textScale;
                int left = Math.clamp(one.x() - plateWidth / 2, 0, Math.max(0, width - plateWidth));
                OptionalInt top = freeTop(plates, left, Math.clamp(one.y() - plateHeight, 0, Math.max(0, height - plateHeight)),
                        plateWidth, plateHeight, height);
                if (top.isPresent()) {
                    plates.add(new Plate(left, top.getAsInt(), plateWidth, text, one.x(), one.y()));
                    labelled.add(one);
                }
            }
            SubmitNodeStorage storage = new SubmitNodeStorage();
            storage.order(0).submitCustomGeometry(new PoseStack(), RenderTypes.debugQuads(), (pose, fills) -> {
                // 连线先画,底板和字盖在上面:线不会划过别的代号
                for (Plate plate : plates) {
                    leader(fills, plate, plateHeight, textScale / 2);
                }
                for (Plate plate : plates) {
                    fill(fills, plate.left(), plate.top(), plate.left() + plate.width(), plate.top() + plateHeight, PLATE_COLOUR);
                }
            });
            for (Plate plate : plates) {
                PoseStack pose = new PoseStack();
                pose.translate(plate.left(), plate.top(), 0f);
                pose.scale(textScale, textScale, 1f);
                storage.order(1).submitText(pose, PLATE_PADDING, PLATE_PADDING, Component.literal(plate.text()).getVisualOrderText(),
                        false, Font.DisplayMode.NORMAL, LightCoordsUtil.FULL_BRIGHT, TEXT_COLOUR, 0, 0);
            }
            try (FeatureRenderDispatcher.PreparedFrame frame = game.gameRenderer.featureRenderDispatcher().prepareFrame(storage);
                 RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                         () -> "numen look labels", RenderPassLayouts.COLOR_DEPTH, target.getColorTextureView(),
                         Optional.empty(), target.getDepthTextureView(), OptionalDouble.empty())) {
                RenderSystem.bindDefaultUniforms(pass);
                FeatureRenderDispatcher.renderAllFeatures(pass, frame);
            }
            return labelled;
        } finally {
            modelView.popMatrix();
        }
    }

    private static void fill(VertexConsumer into, int x0, int y0, int x1, int y1, int argb) {
        into.addVertex(x0, y1, 0f).setColor(argb);
        into.addVertex(x1, y1, 0f).setColor(argb);
        into.addVertex(x1, y0, 0f).setColor(argb);
        into.addVertex(x0, y0, 0f).setColor(argb);
    }

    /** 底板没贴着标记点(被挤开了)时,从底板朝标记点的那条边竖着连一条线过去,看得出这块代号是谁的。 */
    private static void leader(VertexConsumer into, Plate plate, int plateHeight, int half) {
        int from = plate.anchorY() < plate.top() ? plate.anchorY() : plate.top() + plateHeight;
        int to = plate.anchorY() < plate.top() ? plate.top() : plate.anchorY();
        if (to <= from) {
            return;
        }
        int x = Math.clamp(plate.anchorX(), plate.left() + 2 * half, plate.left() + plate.width() - 2 * half);
        fill(into, x - 2 * half, from, x + 2 * half, to, LEADER_EDGE_COLOUR);
        fill(into, x - half, from, x + half, to, LEADER_COLOUR);
    }

    /** 标在图上的字:代号;玩家再带上名字;她自己写 {@code (you)}。 */
    private static String text(SceneEntities.Restored one) {
        if (one.you()) {
            return one.data().id() + " (you)";
        }
        return one.data().name().isBlank() ? one.data().id() : one.data().id() + " " + one.data().name();
    }
}
