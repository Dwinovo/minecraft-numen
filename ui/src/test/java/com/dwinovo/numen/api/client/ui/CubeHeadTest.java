package com.dwinovo.numen.api.client.ui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CubeHeadTest {

    private final float[] out = new float[CubeHead.MAX_FACES * CubeHead.FLOATS_PER_FACE];

    @Test
    void frontPoseShowsOnlyTheFaceAsAnUnrotatedSquare() {
        int n = CubeHead.faces(HeadPose.FRONT, 10, 20, 16, false, out);
        assertEquals(1, n);
        // 左下、右下、右上、左上
        assertEquals(10f, out[0], 1e-4);
        assertEquals(36f, out[1], 1e-4);
        assertEquals(26f, out[2], 1e-4);
        assertEquals(36f, out[3], 1e-4);
        assertEquals(26f, out[4], 1e-4);
        assertEquals(20f, out[5], 1e-4);
        assertEquals(10f, out[6], 1e-4);
        assertEquals(20f, out[7], 1e-4);
        // 皮肤上 (8,8)–(16,16)
        assertEquals(8f / 64f, out[8], 1e-6);
        assertEquals(16f / 64f, out[9], 1e-6);
        assertEquals(16f / 64f, out[10], 1e-6);
        assertEquals(8f / 64f, out[15], 1e-6);
    }

    @Test
    void hatLayerIsShiftedOnTheSkinAndInflated() {
        CubeHead.faces(HeadPose.FRONT, 0, 0, 16, true, out);
        assertEquals(40f / 64f, out[8], 1e-6);
        assertEquals(-1f, out[0], 1e-4, "9/8 of the head: one pixel past each edge at 16px");
        assertEquals(17f, out[1], 1e-4);
    }

    @Test
    void turningRightShowsTheViewersLeftSideOfTheHead() {
        int n = CubeHead.faces(new HeadPose(0f, 40f, 1f, 0f), 0, 0, 16, false, out);
        assertEquals(2, n);
        // 第二个面是她右侧(观看者左手边),贴图 (0,8)
        assertEquals(0f / 64f, out[CubeHead.FLOATS_PER_FACE + 8], 1e-6);
        assertEquals(16f / 64f, out[CubeHead.FLOATS_PER_FACE + 9], 1e-6);
    }

    @Test
    void lookingUpShowsTheUnderside() {
        int n = CubeHead.faces(new HeadPose(25f, 0f, 1f, 0f), 0, 0, 16, false, out);
        assertEquals(2, n);
        assertEquals(16f / 64f, out[CubeHead.FLOATS_PER_FACE + 8], 1e-6, "bottom face at (16,0)");
    }

    @Test
    void lookingDownShowsTheTop() {
        int n = CubeHead.faces(new HeadPose(-14f, 0f, 1f, 0f), 0, 0, 16, false, out);
        assertEquals(2, n);
        assertEquals(8f / 64f, out[CubeHead.FLOATS_PER_FACE + 8], 1e-6, "top face at (8,0)");
    }

    @Test
    void halfwayRoundShowsTheBack() {
        int n = CubeHead.faces(new HeadPose(0f, 180f, 1f, 0f), 0, 0, 16, false, out);
        assertEquals(1, n);
        assertEquals(24f / 64f, out[8], 1e-6);
    }

    @Test
    void scaleShrinksAboutTheCenterAndLiftMovesDown() {
        CubeHead.faces(new HeadPose(0f, 0f, 0.5f, 0.25f), 0, 0, 16, false, out);
        assertEquals(4f, out[0], 1e-4);
        assertEquals(12f + 4f, out[1], 1e-4, "center y = 8 + 0.25 * 16 = 12, bottom = 12 + 4");
        assertTrue(out[2] - out[0] > 7.9f && out[2] - out[0] < 8.1f);
    }
}
