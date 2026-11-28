package com.dwinovo.numen.api.client.ui;

/**
 * 新界面的缓动:一条曲线(iOS 底部弹层那条 cubic-bezier(0.32, 0.72, 0, 1))、三档时长。
 * 一般过渡都走它;弹簧只留给"啵"一下的东西(见 {@link Spring})。
 */
public final class Ease {

    private Ease() {}

    /** 指针反馈、颜色变化。 */
    public static final int T1 = 160;
    /** 淡入淡出、文字换行。 */
    public static final int T2 = 320;
    /** 面板、侧栏、资料面板的伸缩。 */
    public static final int T3 = 480;

    /** t∈[0,1] → [0,1]:cubic-bezier(0.32, 0.72, 0, 1)。 */
    public static float sheet(float t) {
        return bezier(0.32f, 0.72f, 0f, 1f, t);
    }

    /** 原型的 --spring:cubic-bezier(0.34, 1.42, 0.64, 1),冲过终点一点再回来。 */
    public static float spring(float t) {
        return bezier(0.34f, 1.42f, 0.64f, 1f, t);
    }

    /** CSS 默认的 ease:cubic-bezier(0.25, 0.1, 0.25, 1)。 */
    public static float css(float t) {
        return bezier(0.25f, 0.1f, 0.25f, 1f, t);
    }

    /** CSS 的 ease-in-out:cubic-bezier(0.42, 0, 0.58, 1)。 */
    public static float inOut(float t) {
        return bezier(0.42f, 0f, 0.58f, 1f, t);
    }

    /**
     * CSS 的 cubic-bezier(x1, y1, x2, y2):端点 (0,0)、(1,1)。已知横轴进度 {@code x} 求纵轴,
     * 先用牛顿法反解参数、不收敛再二分。
     */
    public static float bezier(float x1, float y1, float x2, float y2, float x) {
        if (x <= 0f) return 0f;
        if (x >= 1f) return 1f;
        float t = x;
        for (int i = 0; i < 8; i++) {
            float err = sample(x1, x2, t) - x;
            if (Math.abs(err) < 1e-5f) return sample(y1, y2, t);
            float d = slope(x1, x2, t);
            if (Math.abs(d) < 1e-6f) break;
            t -= err / d;
        }
        float lo = 0f, hi = 1f;
        t = x;
        for (int i = 0; i < 24; i++) {
            float v = sample(x1, x2, t);
            if (Math.abs(v - x) < 1e-5f) break;
            if (v < x) lo = t; else hi = t;
            t = (lo + hi) / 2f;
        }
        return sample(y1, y2, t);
    }

    private static float sample(float a, float b, float t) {
        return ((1f - 3f * b + 3f * a) * t + (3f * b - 6f * a)) * t * t + 3f * a * t;
    }

    private static float slope(float a, float b, float t) {
        return 3f * (1f - 3f * b + 3f * a) * t * t + 2f * (3f * b - 6f * a) * t + 3f * a;
    }
}
