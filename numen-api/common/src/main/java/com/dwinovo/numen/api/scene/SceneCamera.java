package com.dwinovo.numen.api.scene;

import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import java.util.Optional;
import java.util.function.Predicate;

/**
 * 一张图的相机怎么摆:位置、朝向、投影、图多大、画不画她自己、哪些方块要剖掉。纯计算,只看她眼睛的位置与朝向、中心点、看哪种视角、
 * 拍多大一块;摆法由 {@link SceneRequest.View} 定。她不报相机坐标(body 0015、control 0036):模型自己摆相机很容易摆进墙里。
 *
 * @param centre     图的中心:目标的中间,没有目标是她身体的中间
 * @param position   相机的位置
 * @param yaw        相机的朝向,原版的约定:0 朝南,-90 朝东
 * @param pitch      相机的俯仰,往下为正
 * @param projection 透视的视场角,或正交的半宽
 * @param width      图宽(像素)
 * @param height     图高(像素)
 * @param showsHer   图里画不画她自己
 * @param cut        这一格剖不剖掉(剖掉的当空气画)
 * @param cutAway    剖掉了什么的一句英文,没剖是空串
 * @param facing     相机朝哪的一句英文(回执用)
 */
public record SceneCamera(Vec3 centre, Vec3 position, float yaw, float pitch, Projection projection, int width, int height,
                          boolean showsHer, Predicate<BlockPos> cut, String cutAway, String facing) {

    /** 相机的投影。 */
    public sealed interface Projection {

        /** 透视,竖直方向的视场角(度)。 */
        record Perspective(float fovDegrees) implements Projection {}

        /** 正交,画面水平方向的半宽(格);半高按图的宽高比算。 */
        record Orthographic(float halfWidth) implements Projection {}
    }

    /** 没有目标时中心取身体的中间:眼睛往下这么多格。 */
    private static final double BODY_MIDDLE_BELOW_EYES = 0.7;

    /** 有别的目标时,"从她指向目标的水平方向"短于这么多格就不可靠(几乎重合),改用她自己的朝向。 */
    private static final double MIN_HORIZONTAL_AIM = 1.0;

    /** 一张俯仰超过这么多度,朝向的说法里加上 "and down" 或 "and up"。 */
    private static final float PITCH_WORDED_FROM = 20f;

    /** behind:相机在中心身后 range 的这个倍数、上方 range 的那个倍数。 */
    private static final double BEHIND_BACK_PER_RANGE = 0.55;
    private static final double BEHIND_UP_PER_RANGE = 0.40;
    private static final float BEHIND_FOV = 70f;
    private static final int BEHIND_WIDTH = 1024;
    private static final int BEHIND_HEIGHT = 640;
    /** behind:离"相机到中心"这条线不到这么多格的方块要剖掉。 */
    private static final double BEHIND_CUT_RADIUS = 2.2;
    /** behind:沿这条线量,离中心不到这么多格的不剖:中心所在的那一格(看的就是它)和它后面的都留着。 */
    private static final double BEHIND_CUT_STOPS_BEFORE_CENTRE = 0.25;

    /** above:相机在盒顶(中心往上 range 格)再往上这么多格。 */
    private static final double ABOVE_CLEARANCE = 2.0;
    /** above:正交半宽比 range 多这么多格,盒子正好装下。 */
    private static final double ABOVE_MARGIN = 0.5;
    /**
     * above:图是方的,边长跟着范围走:一格画这么多像素见方,范围大了图跟着大,一格里的东西不变糊。
     * 图拍多大只看这一条;模型那边要不要把它缩小,是它的事。
     */
    private static final int ABOVE_PIXELS_PER_BLOCK = 32;
    /** above:图最小这么大(默认范围 12 正好是它);范围更小,一格摊到的像素更多。 */
    private static final int ABOVE_MIN_SIZE = 800;
    /**
     * above:图的边长至多这么多。这不是为了省:模型接口对图的边长有硬线,超了整个请求被拒,带着这张图的对话之后每一轮都发不出去。
     * 2000 是各家里最紧的那条,Claude Code 与 pi 发图前也都卡在它上面。只有范围 31、32 碰得到,一格约 31 像素。
     */
    private static final int ABOVE_MAX_SIZE = 2000;
    /** above:头顶被盖住时,从中心所在那一层往上数,这么多层以上的全部剖掉(留下中心那一层与它头顶一层)。 */
    private static final int ABOVE_CUT_LAYERS_ABOVE_CENTRE = 2;
    /** above:朝向写死:垂直往下,图的上边是北。原版里朝北是 180 度,俯仰 90 度往下。 */
    private static final float ABOVE_YAW = 180f;
    private static final float ABOVE_PITCH = 90f;
    private static final String ABOVE_FACING = "straight down, north is up";

    /** eyes:视场角比 behind 宽,眼睛看出去的样子。 */
    private static final float EYES_FOV = 85f;
    private static final int EYES_WIDTH = 1024;
    private static final int EYES_HEIGHT = 640;

    /** 八个方位,下标 = 四舍五入的 yaw / 45(朝南为 0,往西转为正)。 */
    private static final String[] COMPASS = {"south", "south-west", "west", "north-west", "north", "north-east", "east", "south-east"};

    /**
     * 摆相机。
     *
     * @param range   盒子的半边
     * @param her     她的眼睛与朝向
     * @param other   中心要放在哪:看的是她以外的东西时它的中间;看她自己(没有目标,或目标就是她)是空
     * @param isAir   这一格是不是空气({@code above} 要看中心头顶有没有东西盖着)
     * @param boxTopY 盒子最上面一层的 y
     */
    public static SceneCamera of(SceneRequest.View view, int range, Scene.Viewpoint her, Optional<Vec3> other,
                                 Predicate<BlockPos> isAir, int boxTopY) {
        Vec3 eyes = new Vec3(her.x(), her.y(), her.z());
        Vec3 centre = other.orElse(new Vec3(her.x(), her.y() - BODY_MIDDLE_BELOW_EYES, her.z()));
        return switch (view) {
            case BEHIND -> behind(range, her, eyes, centre, other.isPresent());
            case ABOVE -> above(range, centre, isAir, boxTopY);
            case EYES -> eyes(her, eyes, centre, other.isPresent());
        };
    }

    private static SceneCamera behind(int range, Scene.Viewpoint her, Vec3 eyes, Vec3 centre, boolean aimedAtOther) {
        Vec3 forward = horizontalForward(her, eyes, centre, aimedAtOther);
        Vec3 position = centre.subtract(forward.scale(BEHIND_BACK_PER_RANGE * range)).add(0, BEHIND_UP_PER_RANGE * range, 0);
        float[] aim = aim(position, centre, her.yaw(), her.pitch());
        // 只剖中心所在那一层和更高的:脚下的地、目标摆在上面的那一层都留着
        int lowest = Mth.floor(centre.y);
        Predicate<BlockPos> cut = pos -> pos.getY() >= lowest && inTheWay(pos, position, centre);
        return new SceneCamera(centre, position, aim[0], aim[1], new Projection.Perspective(BEHIND_FOV), BEHIND_WIDTH,
                BEHIND_HEIGHT, true, cut, "blocks between the camera and the centre", facing(aim[0], aim[1]));
    }

    private static SceneCamera above(int range, Vec3 centre, Predicate<BlockPos> isAir, int boxTopY) {
        Vec3 position = new Vec3(centre.x, centre.y + range + ABOVE_CLEARANCE, centre.z);
        int centreLayer = Mth.floor(centre.y);
        boolean covered = false;
        for (int y = centreLayer + 1; y <= boxTopY && !covered; y++) {
            covered = !isAir.test(new BlockPos(Mth.floor(centre.x), y, Mth.floor(centre.z)));
        }
        int cutFrom = centreLayer + ABOVE_CUT_LAYERS_ABOVE_CENTRE;
        Predicate<BlockPos> cut = covered ? pos -> pos.getY() >= cutFrom : pos -> false;
        String cutAway = covered ? "everything from y=" + cutFrom + " up, because the centre is under cover" : "";
        double halfWidth = range + ABOVE_MARGIN;
        int size = Mth.clamp((int) Math.round(2 * halfWidth * ABOVE_PIXELS_PER_BLOCK), ABOVE_MIN_SIZE, ABOVE_MAX_SIZE);
        return new SceneCamera(centre, position, ABOVE_YAW, ABOVE_PITCH, new Projection.Orthographic((float) halfWidth),
                size, size, true, cut, cutAway, ABOVE_FACING);
    }

    private static SceneCamera eyes(Scene.Viewpoint her, Vec3 eyes, Vec3 centre, boolean aimedAtOther) {
        float[] aim = aimedAtOther ? aim(eyes, centre, her.yaw(), her.pitch()) : new float[] {her.yaw(), her.pitch()};
        return new SceneCamera(centre, eyes, aim[0], aim[1], new Projection.Perspective(EYES_FOV), EYES_WIDTH, EYES_HEIGHT,
                false, pos -> false, "", facing(aim[0], aim[1]));
    }

    /**
     * 这张图里看向某一点的那条视线从哪出发:透视是相机的位置;正交的视线都与相机的朝向平行,从这一点沿朝向退回到相机所在的那个平面。
     */
    public Vec3 sightFrom(Vec3 point) {
        return switch (projection) {
            case Projection.Perspective perspective -> position;
            case Projection.Orthographic orthographic -> {
                Vec3 forward = Vec3.directionFromRotation(pitch, yaw);
                yield point.subtract(forward.scale(point.subtract(position).dot(forward)));
            }
        };
    }

    /** 水平的"前":看她自己是她的朝向;看别的是从她指向目标的水平方向,水平距离太近用她的朝向。 */
    private static Vec3 horizontalForward(Scene.Viewpoint her, Vec3 eyes, Vec3 centre, boolean aimedAtOther) {
        if (aimedAtOther) {
            double dx = centre.x - eyes.x;
            double dz = centre.z - eyes.z;
            double length = Math.hypot(dx, dz);
            if (length >= MIN_HORIZONTAL_AIM) {
                return new Vec3(dx / length, 0, dz / length);
            }
        }
        double yaw = Math.toRadians(her.yaw());
        return new Vec3(-Math.sin(yaw), 0, Math.cos(yaw));
    }

    /** 从 {@code from} 看向 {@code to} 的 yaw 与 pitch;两点重合时用给定的。 */
    private static float[] aim(Vec3 from, Vec3 to, float fallbackYaw, float fallbackPitch) {
        Vec3 direction = to.subtract(from);
        if (direction.lengthSqr() < 1.0e-9) {
            return new float[] {fallbackYaw, fallbackPitch};
        }
        float yaw = (float) Math.toDegrees(Math.atan2(-direction.x, direction.z));
        float pitch = (float) -Math.toDegrees(Math.asin(direction.y / direction.length()));
        return new float[] {yaw, pitch};
    }

    /** 这一格挡在相机与中心之间:沿"相机到中心"这条线量它还没到中心跟前,离这条线又不到 {@value #BEHIND_CUT_RADIUS} 格。 */
    private static boolean inTheWay(BlockPos pos, Vec3 camera, Vec3 centre) {
        Vec3 cell = Vec3.atCenterOf(pos);
        Vec3 along = centre.subtract(camera);
        double length = along.length();
        double run = cell.subtract(camera).dot(along) / length;
        if (run > length - BEHIND_CUT_STOPS_BEFORE_CENTRE) {
            return false;
        }
        Vec3 nearest = camera.add(along.scale(Math.max(run, 0.0) / length));
        return cell.distanceToSqr(nearest) < BEHIND_CUT_RADIUS * BEHIND_CUT_RADIUS;
    }

    /** 朝向的说法:八个方位,俯仰超过 {@value #PITCH_WORDED_FROM} 度加 {@code and down} / {@code and up}。 */
    public static String facing(float yaw, float pitch) {
        String compass = COMPASS[Math.floorMod(Math.round(yaw / 45f), 8)];
        if (pitch > PITCH_WORDED_FROM) {
            return compass + " and down";
        }
        if (pitch < -PITCH_WORDED_FROM) {
            return compass + " and up";
        }
        return compass;
    }
}
