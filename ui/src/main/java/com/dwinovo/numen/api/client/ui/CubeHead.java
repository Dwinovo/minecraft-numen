package com.dwinovo.numen.api.client.ui;

/**
 * 立方体头的几何:六个面各取皮肤贴图上头(或帽子层)的那一块,按姿态转、缩、挪,算出屏幕上能看见的面的四个角与贴图坐标。
 * 纯数学,画布实现只管把结果逐面贴出去。
 *
 * <p>坐标系:x 向右、y 向下、z 朝向看的人。姿态的变换顺序是 缩放 → 绕竖轴转 → 绕横轴转 → 竖直位移,
 * 正交投影(丢掉 z)。朝向背面的面不输出;凸的立方体在正交投影下可见的面互不重叠,所以不需要深度。
 * 贴图是 64×64 的标准皮肤:头在 (0,0)–(32,16),帽子层同样的排布右移 32。
 */
public final class CubeHead {

    private CubeHead() {}

    /** 帽子层比头大一圈:8 像素的头外扩 0.5 像素。 */
    public static final float HAT_INFLATE = 9f / 8f;

    /** 每个面输出多少个浮点:四个角的 (x, y) 八个,再接四个角的 (u, v) 八个。 */
    public static final int FLOATS_PER_FACE = 16;
    /** 一颗头最多输出的面数。 */
    public static final int MAX_FACES = 6;

    private static final float TEX = 64f;

    /**
     * 面的定义:朝外的法线、贴图 u 方向、贴图 v 方向(都在头自己的坐标里),以及它在皮肤上的左上角。
     * 与原版皮肤排布一致:观看者右手边是她的左侧(贴图的 left),左手边是她的右侧。
     */
    private enum Face {
        FRONT(0, 0, 1, 1, 0, 0, 0, 1, 0, 8, 8),
        BACK(0, 0, -1, -1, 0, 0, 0, 1, 0, 24, 8),
        VIEWER_RIGHT(1, 0, 0, 0, 0, -1, 0, 1, 0, 16, 8),
        VIEWER_LEFT(-1, 0, 0, 0, 0, 1, 0, 1, 0, 0, 8),
        TOP(0, -1, 0, 1, 0, 0, 0, 0, 1, 8, 0),
        BOTTOM(0, 1, 0, 1, 0, 0, 0, 0, -1, 16, 0);

        final float nx, ny, nz, rx, ry, rz, dx, dy, dz;
        final int u, v;

        Face(float nx, float ny, float nz, float rx, float ry, float rz, float dx, float dy, float dz, int u, int v) {
            this.nx = nx;
            this.ny = ny;
            this.nz = nz;
            this.rx = rx;
            this.ry = ry;
            this.rz = rz;
            this.dx = dx;
            this.dy = dy;
            this.dz = dz;
            this.u = u;
            this.v = v;
        }
    }

    private static final Face[] FACES = Face.values();

    /**
     * @param pose    姿态
     * @param x       头的左上角(无姿态时)
     * @param y       头的左上角
     * @param size    头的边长
     * @param hat     false = 头的六个面;true = 帽子层(贴图右移 32,几何外扩 {@link #HAT_INFLATE})
     * @param out     至少 {@link #MAX_FACES} × {@link #FLOATS_PER_FACE} 个浮点;每面依次是
     *                左下、右下、右上、左上四个角的屏幕 (x, y),再是同样顺序的贴图 (u, v)(已除以 64)
     * @return 输出了几个面
     */
    public static int faces(HeadPose pose, float x, float y, float size, boolean hat, float[] out) {
        float half = size / 2f * pose.scale() * (hat ? HAT_INFLATE : 1f);
        double rx = Math.toRadians(pose.pitchDeg()), ry = Math.toRadians(pose.yawDeg());
        float cxr = (float) Math.cos(rx), sxr = (float) Math.sin(rx);
        float cyr = (float) Math.cos(ry), syr = (float) Math.sin(ry);
        float cx = x + size / 2f;
        float cy = y + size / 2f + pose.lift() * size;
        int n = 0;
        for (Face f : FACES) {
            // 法线转过去朝不朝人
            float ny1 = f.ny, nz1 = -f.nx * syr + f.nz * cyr;
            float nz2 = ny1 * sxr + nz1 * cxr;
            if (nz2 <= 1e-4f) continue;
            int o = n * FLOATS_PER_FACE;
            for (int c = 0; c < 4; c++) {
                // 角的顺序:左下(0,1)、右下(1,1)、右上(1,0)、左上(0,0)
                float su = (c == 1 || c == 2) ? 1f : 0f;
                float sv = (c == 0 || c == 1) ? 1f : 0f;
                float a = 2 * su - 1, b = 2 * sv - 1;
                float px = (f.nx + f.rx * a + f.dx * b) * half;
                float py = (f.ny + f.ry * a + f.dy * b) * half;
                float pz = (f.nz + f.rz * a + f.dz * b) * half;
                // 先绕竖轴再绕横轴
                float x1 = px * cyr + pz * syr;
                float z1 = -px * syr + pz * cyr;
                float y2 = py * cxr - z1 * sxr;
                out[o + c * 2] = cx + x1;
                out[o + c * 2 + 1] = cy + y2;
                out[o + 8 + c * 2] = (f.u + (hat ? 32 : 0) + su * 8) / TEX;
                out[o + 8 + c * 2 + 1] = (f.v + sv * 8) / TEX;
            }
            n++;
        }
        return n;
    }
}
