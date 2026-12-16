package com.dwinovo.numen.api.scene;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 相机怎么摆:三种视角的位置、朝向、投影;朝向的八个方位说法。 */
class SceneCameraTest {

    /** 她站在原点,眼睛高 1.62,朝南(yaw 0)平视。 */
    private static final Scene.Viewpoint HER = new Scene.Viewpoint(7, 0.0, 1.62, 0.0, 0f, 0f);

    private static SceneCamera of(SceneRequest.View view, int range, Optional<Vec3> other) {
        return SceneCamera.of(view, range, HER, other);
    }

    @Test
    void behindHerStandsBackAndAboveAndLooksAtHerBody() {
        SceneCamera camera = of(SceneRequest.View.BEHIND, 20, Optional.empty());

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
        assertEquals("south and down", camera.facing());
    }

    @Test
    void behindAnotherTargetStandsOnTheFarSideFromHer() {
        // 目标在她正东 10 格:相机在目标的西边,朝东看
        SceneCamera camera = of(SceneRequest.View.BEHIND, 20, Optional.of(new Vec3(10.0, 1.0, 0.0)));

        assertEquals(10.0 - 11.0, camera.position().x, 1e-9);
        assertEquals(0.0, camera.position().z, 1e-9);
        assertEquals(-90f, camera.yaw(), 1e-3);
        assertEquals("east and down", camera.facing());
    }

    @Test
    void aTargetCloserThanOneBlockLeavesTheFrontToHerOwnFacing() {
        Scene.Viewpoint facingWest = new Scene.Viewpoint(7, 0.0, 1.62, 0.0, 90f, 0f);

        SceneCamera camera = SceneCamera.of(SceneRequest.View.BEHIND, 20, facingWest, Optional.of(new Vec3(0.4, 1.0, 0.3)));

        assertTrue(camera.position().x > 0.4, "behind a westward look is to the east: " + camera.position());
    }

    @Test
    void aboveLooksStraightDownWithNorthAtTheTopOnASquareOrthographicPicture() {
        SceneCamera camera = of(SceneRequest.View.ABOVE, 12, Optional.of(new Vec3(5.5, 64.5, -3.5)));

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
        // 一格 32 像素:范围 12 是 25 格 = 800,范围 20 是 41 格 = 1312,范围 29 是 59 格 = 1888;再大的卡在 1920
        assertEquals(800, aboveSize(4), "a small range keeps the smallest picture");
        assertEquals(800, aboveSize(12));
        assertEquals(1312, aboveSize(20));
        assertEquals(1888, aboveSize(29));
        assertEquals(1920, aboveSize(30));
        assertEquals(1920, aboveSize(32), "the longest edge a picture may have");
    }

    private static int aboveSize(int range) {
        SceneCamera camera = of(SceneRequest.View.ABOVE, range, Optional.empty());
        assertEquals(camera.width(), camera.height(), "square");
        return camera.width();
    }

    @Test
    void sightLinesStartAtTheCameraInPerspectiveAndRunParallelFromAbove() {
        SceneCamera behind = of(SceneRequest.View.BEHIND, 20, Optional.empty());
        SceneCamera above = of(SceneRequest.View.ABOVE, 12, Optional.of(new Vec3(5.5, 64.5, -3.5)));
        Vec3 point = new Vec3(9.0, 60.0, -7.0);

        assertEquals(behind.position(), behind.sightFrom(point));
        Vec3 from = above.sightFrom(point);
        assertEquals(9.0, from.x, 1e-6);
        assertEquals(above.position().y, from.y, 1e-6);
        assertEquals(-7.0, from.z, 1e-6);
    }

    @Test
    void eyesSitAtHerEyesAndDoNotShowHer() {
        SceneCamera camera = of(SceneRequest.View.EYES, 12, Optional.empty());

        assertEquals(new Vec3(0.0, 1.62, 0.0), camera.position());
        assertEquals(0f, camera.yaw());
        assertEquals(0f, camera.pitch());
        assertEquals(new SceneCamera.Projection.Perspective(85f), camera.projection());
        assertFalse(camera.showsHer());
        assertEquals("south", camera.facing());
    }

    @Test
    void eyesAimedAtATargetTurnTowardsIt() {
        SceneCamera camera = of(SceneRequest.View.EYES, 12, Optional.of(new Vec3(0.0, 1.62, -8.0)));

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
