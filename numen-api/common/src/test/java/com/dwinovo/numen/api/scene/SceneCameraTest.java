package com.dwinovo.numen.api.scene;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 相机怎么摆:三种视角的位置、朝向、投影、剖不剖;朝向的八个方位说法。 */
class SceneCameraTest {

    /** 她站在原点,眼睛高 1.62,朝南(yaw 0)平视。 */
    private static final Scene.Viewpoint HER = new Scene.Viewpoint(7, 0.0, 1.62, 0.0, 0f, 0f);
    private static final Predicate<BlockPos> ALL_AIR = pos -> true;

    private static SceneCamera of(SceneRequest.View view, int range, Optional<Vec3> other, Predicate<BlockPos> isAir) {
        return SceneCamera.of(view, range, HER, other, isAir, 100);
    }

    @Test
    void behindHerStandsBackAndAboveAndLooksAtHerBody() {
        SceneCamera camera = of(SceneRequest.View.BEHIND, 20, Optional.empty(), ALL_AIR);

        assertEquals(new Vec3(0.0, 1.62 - 0.7, 0.0), camera.centre());
        // 她朝南(+Z),相机在北边(-Z):身后 0.55 * 20 = 11 格,上方 0.40 * 20 = 8 格
        assertEquals(0.0, camera.position().x, 1e-9);
        assertEquals(0.92 + 8.0, camera.position().y, 1e-9);
        assertEquals(-11.0, camera.position().z, 1e-9);
        assertEquals(0f, camera.yaw(), 1e-3);
        assertTrue(camera.pitch() > 20f, "looking down at her: " + camera.pitch());
        assertEquals(new SceneCamera.Projection.Perspective(70f), camera.projection());
        assertEquals(1024, camera.width());
        assertEquals(640, camera.height());
        assertTrue(camera.showsHer());
        assertEquals("blocks between the camera and the centre", camera.cutAway());
        assertEquals("south and down", camera.facing());
    }

    @Test
    void behindAnotherTargetStandsOnTheFarSideFromHer() {
        // 目标在她正东 10 格:相机在目标的西边,朝东看
        SceneCamera camera = of(SceneRequest.View.BEHIND, 20, Optional.of(new Vec3(10.0, 1.0, 0.0)), ALL_AIR);

        assertEquals(10.0 - 11.0, camera.position().x, 1e-9);
        assertEquals(0.0, camera.position().z, 1e-9);
        assertEquals(-90f, camera.yaw(), 1e-3);
        assertEquals("east and down", camera.facing());
    }

    @Test
    void aTargetCloserThanOneBlockLeavesTheFrontToHerOwnFacing() {
        Scene.Viewpoint facingWest = new Scene.Viewpoint(7, 0.0, 1.62, 0.0, 90f, 0f);

        SceneCamera camera = SceneCamera.of(SceneRequest.View.BEHIND, 20, facingWest, Optional.of(new Vec3(0.4, 1.0, 0.3)),
                ALL_AIR, 20);

        assertTrue(camera.position().x > 0.4, "behind a westward look is to the east: " + camera.position());
    }

    @Test
    void behindCutsWhatStandsBetweenTheCameraAndTheCentre() {
        SceneCamera camera = of(SceneRequest.View.BEHIND, 20, Optional.empty(), ALL_AIR);
        Vec3 camPos = camera.position();
        Vec3 middle = camera.centre();
        BlockPos onTheLine = BlockPos.containing(camPos.add(middle.subtract(camPos).scale(0.5)));

        assertTrue(camera.cut().test(onTheLine));
        assertFalse(camera.cut().test(onTheLine.offset(6, 0, 0)), "far from the line stays");
    }

    @Test
    void behindLeavesTheFloorUnderHerAndTheWallInFrontOfHer() {
        // 她朝南站在 (0,0,0) 这一格的正中:身后贴着她的那一格墙挡着她,要剖;脚下的地、她面前的墙不挡,留着
        Scene.Viewpoint inTheCell = new Scene.Viewpoint(7, 0.5, 1.62, 0.5, 0f, 0f);
        SceneCamera camera = SceneCamera.of(SceneRequest.View.BEHIND, 20, inTheCell, Optional.empty(), ALL_AIR, 100);

        assertTrue(camera.cut().test(new BlockPos(0, 0, -1)), "the wall right behind her goes");
        assertTrue(camera.cut().test(new BlockPos(0, 1, -1)));
        assertFalse(camera.cut().test(new BlockPos(0, -1, 0)), "the floor under her stays");
        assertFalse(camera.cut().test(new BlockPos(0, -1, -2)), "the floor behind her stays");
        assertFalse(camera.cut().test(new BlockPos(0, 0, 1)), "the wall in front of her stays");
    }

    @Test
    void behindLeavesTheTargetCellItself() {
        // 看的是地上的一格(比如箱子):它自己和它脚下那一层都不剖
        BlockPos chest = new BlockPos(10, 0, 0);
        SceneCamera camera = of(SceneRequest.View.BEHIND, 20, Optional.of(Vec3.atCenterOf(chest)), ALL_AIR);

        assertFalse(camera.cut().test(chest));
        assertFalse(camera.cut().test(chest.offset(-2, -1, 0)), "the ground it stands on stays");
        assertTrue(camera.cut().test(chest.offset(-2, 0, 0)), "a block on the near side of it goes");
    }

    @Test
    void aboveLooksStraightDownWithNorthAtTheTopOnASquareOrthographicPicture() {
        SceneCamera camera = of(SceneRequest.View.ABOVE, 12, Optional.of(new Vec3(5.5, 64.5, -3.5)), ALL_AIR);

        assertEquals(new Vec3(5.5, 64.5 + 12 + 2, -3.5), camera.position());
        assertEquals(180f, camera.yaw());
        assertEquals(90f, camera.pitch());
        assertEquals(new SceneCamera.Projection.Orthographic(12.5f), camera.projection());
        assertEquals(800, camera.width());
        assertEquals(800, camera.height());
        assertTrue(camera.showsHer());
        assertEquals("straight down, north is up", camera.facing());
    }

    @Test
    void theAbovePictureGrowsWithTheRangeSoABlockKeepsItsPixels() {
        // 一格 32 像素:范围 12 是 25 格 = 800,范围 20 是 41 格 = 1312,范围 30 是 61 格 = 1952;再大的卡在 2000
        assertEquals(800, aboveSize(4), "a small range keeps the smallest picture");
        assertEquals(800, aboveSize(12));
        assertEquals(1312, aboveSize(20));
        assertEquals(1952, aboveSize(30));
        assertEquals(2000, aboveSize(32), "the longest edge a picture may have");
    }

    private static int aboveSize(int range) {
        SceneCamera camera = of(SceneRequest.View.ABOVE, range, Optional.empty(), ALL_AIR);
        assertEquals(camera.width(), camera.height(), "square");
        return camera.width();
    }

    @Test
    void aboveCutsWholeLayersOnlyWhenTheCentreIsUnderCover() {
        Vec3 centre = new Vec3(0.5, 64.5, 0.5);
        Predicate<BlockPos> roofAt67 = pos -> !(pos.getX() == 0 && pos.getZ() == 0 && pos.getY() == 67);

        SceneCamera covered = of(SceneRequest.View.ABOVE, 12, Optional.of(centre), roofAt67);
        SceneCamera open = of(SceneRequest.View.ABOVE, 12, Optional.of(centre), ALL_AIR);

        assertEquals("everything from y=66 up, because the centre is under cover", covered.cutAway());
        assertTrue(covered.cut().test(new BlockPos(9, 66, -9)), "the layer from 66 up goes, wherever it is");
        assertTrue(covered.cut().test(new BlockPos(0, 80, 3)));
        assertFalse(covered.cut().test(new BlockPos(0, 65, 0)), "the centre's own layer and the one above it stay");
        assertEquals("", open.cutAway());
        assertFalse(open.cut().test(new BlockPos(0, 67, 0)));
    }

    @Test
    void aCoverAboveTheBoxDoesNotCount() {
        // 盖板在盒顶(20)之上:盒子里头顶没东西
        Predicate<BlockPos> roofAt30 = pos -> pos.getY() != 30;

        SceneCamera camera = SceneCamera.of(SceneRequest.View.ABOVE, 12, HER, Optional.of(new Vec3(0.5, 5.5, 0.5)), roofAt30, 20);

        assertEquals("", camera.cutAway());
    }

    @Test
    void sightLinesStartAtTheCameraInPerspectiveAndRunParallelFromAbove() {
        SceneCamera behind = of(SceneRequest.View.BEHIND, 20, Optional.empty(), ALL_AIR);
        SceneCamera above = of(SceneRequest.View.ABOVE, 12, Optional.of(new Vec3(5.5, 64.5, -3.5)), ALL_AIR);
        Vec3 point = new Vec3(9.0, 60.0, -7.0);

        assertEquals(behind.position(), behind.sightFrom(point));
        Vec3 from = above.sightFrom(point);
        assertEquals(9.0, from.x, 1e-6);
        assertEquals(above.position().y, from.y, 1e-6);
        assertEquals(-7.0, from.z, 1e-6);
    }

    @Test
    void eyesSitAtHerEyesAndShowNeitherHerNorACut() {
        SceneCamera camera = of(SceneRequest.View.EYES, 12, Optional.empty(), ALL_AIR);

        assertEquals(new Vec3(0.0, 1.62, 0.0), camera.position());
        assertEquals(0f, camera.yaw());
        assertEquals(0f, camera.pitch());
        assertEquals(new SceneCamera.Projection.Perspective(85f), camera.projection());
        assertFalse(camera.showsHer());
        assertEquals("", camera.cutAway());
        assertFalse(camera.cut().test(new BlockPos(0, 1, 1)));
        assertEquals("south", camera.facing());
    }

    @Test
    void eyesAimedAtATargetTurnTowardsIt() {
        SceneCamera camera = of(SceneRequest.View.EYES, 12, Optional.of(new Vec3(0.0, 1.62, -8.0)), ALL_AIR);

        assertEquals(180f, Math.abs(camera.yaw()), 1e-3);
        assertEquals(0f, camera.pitch(), 1e-3);
        assertEquals("north", camera.facing());
    }

    @Test
    void facingNamesTheEightCompassPointsByVanillaYaw() {
        assertEquals("south", SceneCamera.facing(0f, 0f));
        assertEquals("south-west", SceneCamera.facing(45f, 0f));
        assertEquals("west", SceneCamera.facing(90f, 0f));
        assertEquals("north-west", SceneCamera.facing(135f, 0f));
        assertEquals("north", SceneCamera.facing(180f, 0f));
        assertEquals("north", SceneCamera.facing(-180f, 0f));
        assertEquals("north-east", SceneCamera.facing(-135f, 0f));
        assertEquals("east", SceneCamera.facing(-90f, 0f));
        assertEquals("south-east", SceneCamera.facing(-45f, 0f));
        assertEquals("south", SceneCamera.facing(359f, 0f));
    }

    @Test
    void facingAddsDownOrUpOnlyPastTwentyDegrees() {
        assertEquals("east", SceneCamera.facing(-90f, 20f));
        assertEquals("east and down", SceneCamera.facing(-90f, 20.5f));
        assertEquals("east", SceneCamera.facing(-90f, -20f));
        assertEquals("east and up", SceneCamera.facing(-90f, -35f));
    }
}
