package com.dwinovo.numen.api.client.ui;

/**
 * 一个随时间走向目标的数:换目标时从此刻的值重新出发、时长重新计(网页里 CSS transition 的行为),
 * 走的曲线是 {@link Ease#sheet}。侧栏的宽、资料面板的宽、悬停的底色、淡入淡出都用它,时间由调用方注入。
 */
public final class Tween {

    /** 走的曲线:原型里最多的是 sheet,"啵"一下的用 spring,换字的淡入淡出是 CSS 默认的 ease。 */
    public enum Curve { SHEET, SPRING, CSS }

    private Curve curve = Curve.SHEET;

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
        float e = switch (curve) {
            case SHEET -> Ease.sheet(t);
            case SPRING -> Ease.spring(t);
            case CSS -> Ease.css(t);
        };
        return from + (to - from) * e;
    }

    /**
     * 往 {@code target} 走;已经朝它走着就不动(不每帧重启)。{@code durationMs} 为 0 = 直接到位(减少动效)。
     */
    public void to(float target, int durationMs, long nowMs) {
        to(target, durationMs, nowMs, Curve.SHEET);
    }

    /** 同 {@link #to(float, int, long)},指定这一程走的曲线。 */
    public void to(float target, int durationMs, long nowMs, Curve curve) {
        if (target == this.to) return;
        float current = at(nowMs);   // 先按旧曲线取此刻的值,再换曲线:半路换目标不跳
        // CSS 的"反向缩短":走到一半又折回起点,回程只花走过的那一份时间(悬停进出得快时不拖泥带水)
        int dur = durationMs;
        if (running(nowMs) && target == this.from && this.to != this.from) {
            float frac = (current - this.from) / (this.to - this.from);
            dur = Math.max(1, Math.round(durationMs * Math.max(0f, Math.min(1f, frac))));
        }
        this.curve = curve;
        this.from = current;
        this.to = target;
        this.startMs = nowMs;
        this.durationMs = durationMs == 0 ? 0 : dur;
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
