package com.dwinovo.numen.api.client.ui;

/**
 * 一个随时间走向目标的数:换目标时从此刻的值重新出发、时长重新计(网页里 CSS transition 的行为),
 * 走的曲线是 {@link Ease#sheet}。侧栏的宽、资料面板的宽、悬停的底色、淡入淡出都用它,时间由调用方注入。
 */
public final class Tween {

    private float from;
    private float to;
    private long startMs;
    private int durationMs;

    public Tween(float at) {
        this.from = at;
        this.to = at;
    }

    /** 此刻的值。 */
    public float at(long nowMs) {
        if (durationMs <= 0 || nowMs >= startMs + durationMs) return to;
        if (nowMs <= startMs) return from;
        float t = (nowMs - startMs) / (float) durationMs;
        return from + (to - from) * Ease.sheet(t);
    }

    /**
     * 往 {@code target} 走;已经朝它走着就不动(不每帧重启)。{@code durationMs} 为 0 = 直接到位(减少动效)。
     */
    public void to(float target, int durationMs, long nowMs) {
        if (target == this.to) return;
        this.from = at(nowMs);
        this.to = target;
        this.startMs = nowMs;
        this.durationMs = durationMs;
    }

    /** 直接放在 {@code value}。 */
    public void snap(float value) {
        this.from = value;
        this.to = value;
        this.durationMs = 0;
    }

    public float target() {
        return to;
    }

    public boolean running(long nowMs) {
        return durationMs > 0 && nowMs < startMs + durationMs;
    }
}
