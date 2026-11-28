package com.dwinovo.numen.api.client.ui;

/**
 * 一颗立方体头的动作:每颗头自己一组弹簧,朝"该有的样子"走。
 * <ul>
 *   <li>闲着:正面朝前,原大小。鼠标在她那一行上时({@link Look})头朝鼠标转,略放大、上浮;移开带弹性回正。</li>
 *   <li>忙碌(在想或在干活):缩成小方块,像掉落物一样自转、上下浮动,下面一团影子。</li>
 *   <li>忙碌转闲:转到最近的正面再停,"啵"地长回原样。</li>
 * </ul>
 * 数值照原型:转向上下 ±26°、左右 ±32°,闲时放大 1.08,忙时缩到 0.5、低头 14°、自转 150°/s,浮动速率 2.6 rad/s、幅度 0.1 个头高。
 */
public final class HeadMotion {

    /** 头朝着鼠标的角度(度):{@code yaw} 为正朝右,{@code pitch} 为正朝上。 */
    public record Look(float yawDeg, float pitchDeg) {}

    /** 左右最多转多少度、上下最多转多少度。 */
    public static final float LOOK_YAW_MAX = 32f;
    public static final float LOOK_PITCH_MAX = 26f;
    /** 鼠标离头心多远算转满:头边长的这么多倍。 */
    public static final float LOOK_REACH = 1.6f;

    private static final float BUSY_PITCH = -14f;
    private static final float BUSY_SCALE = 0.5f;
    private static final float LOOK_SCALE = 1.08f;
    private static final float SPIN_DEG_PER_SEC = 150f;
    private static final float BOB_RATE = 2.6f;
    private static final float BOB_AMPLITUDE = 0.1f;
    private static final float LOOK_LIFT = 0.04f;
    /** 转回正面后这么久之内,缩放弹簧用更软的参数让"啵"那一下多弹一会儿。 */
    private static final long POP_MS = 900;
    private static final float STEPS_PER_SEC = 60f;

    private final Spring pitch;
    private final Spring yaw = new Spring(0f, 180f, 20f);
    private final Spring size;
    private final Spring bob;
    private float spin;
    private float phase;
    private boolean busy;
    /** 转回正面时要停在的角度(360 的整数倍);只在 {@link #settling} 时有意义。 */
    private float settleAt;
    private boolean settling;
    private long popUntilMs;
    private boolean looking;

    public HeadMotion(boolean busy, float phase) {
        this.busy = busy;
        this.phase = phase;
        this.pitch = new Spring(busy ? BUSY_PITCH : 0f, 180f, 20f);
        this.size = new Spring(busy ? BUSY_SCALE : 1f, 260f, 24f);
        this.bob = new Spring(busy ? 1f : 0f, 120f, 18f);
        this.spin = busy ? SPIN_DEG_PER_SEC : 0f;
    }

    /**
     * 推进一帧。
     *
     * @param busy    她此刻在想或在干活
     * @param look    鼠标在她那一行上时朝哪看;没有为 null(忙碌时不看)
     * @param nowMs   单调时钟毫秒
     * @param dt      距上一帧的秒数,调用方夹在 1/4 之内(再长就是卡住了,不补)
     * @param reduced 减少动效:直接到位
     */
    public void update(boolean busy, Look look, long nowMs, float dt, boolean reduced) {
        if (busy != this.busy) {
            this.busy = busy;
            if (busy) {
                size.stiffness = 220f;
                size.damping = 26f;
                settling = false;
            } else {
                spin = 0f;
                settleAt = (float) Math.ceil((yaw.x + 20f) / 360f) * 360f;
                settling = true;
                yaw.stiffness = 140f;
                yaw.damping = 16f;
                size.stiffness = 340f;
                size.damping = 13f;
                popUntilMs = nowMs + POP_MS;
            }
        }
        if (popUntilMs != 0 && nowMs > popUntilMs) {
            popUntilMs = 0;
            size.stiffness = 260f;
            size.damping = 24f;
            yaw.stiffness = 180f;
            yaw.damping = 20f;
        }
        Look gaze = busy ? null : look;
        looking = gaze != null;
        // 弹簧按不大于 1/60 秒的小步推进(原型的积分步长):帧率高低、卡一下都不改动画快慢
        int steps = Math.max(1, (int) Math.ceil(dt * STEPS_PER_SEC));
        float h = dt / steps;
        for (int i = 0; i < steps; i++) {
            advance(busy, gaze, h, reduced);
        }
        if (reduced && busy) {
            // 减少动效时不自转不浮动:定格在忙碌的小方块上
            yaw.snap(0f);
            bob.snap(1f);
        }
    }

    /** 推进一小步。 */
    private void advance(boolean busy, Look gaze, float dt, boolean reduced) {
        phase += dt;
        size.target = busy ? BUSY_SCALE : (looking ? LOOK_SCALE : 1f);
        bob.target = busy ? 1f : 0f;
        pitch.target = busy ? BUSY_PITCH : (looking ? gaze.pitchDeg() : 0f);
        if (busy) {
            spin += (SPIN_DEG_PER_SEC - spin) * Math.min(1f, dt * 4f);
            yaw.x += spin * dt;
            yaw.v = 0f;
            yaw.target = yaw.x;
        } else if (settling) {
            yaw.target = settleAt;
            if (Math.abs(yaw.x - settleAt) < 0.5f && Math.abs(yaw.v) < 2f) {
                yaw.snap(0f);
                settling = false;
            }
        } else {
            yaw.target = looking ? gaze.yawDeg() : 0f;
        }
        pitch.step(dt, reduced);
        yaw.step(dt, reduced);
        size.step(dt, reduced);
        bob.step(dt, reduced);
    }

    /** 此刻的姿态:位移是头边长的倍数,向下为正。 */
    public HeadPose pose() {
        float lift = bob.x * BOB_AMPLITUDE * (float) Math.sin(phase * BOB_RATE) - (looking ? LOOK_LIFT : 0f);
        return new HeadPose(pitch.x, yaw.x, Math.max(0.001f, size.x), lift);
    }

    /** 脚下影子的不透明度 0..1:忙碌时有,闲着没有。 */
    public float shadow() {
        return Math.max(0f, Math.min(1f, bob.x));
    }

    public boolean busy() {
        return busy;
    }

    /**
     * 鼠标相对头心的偏移换成朝向:离得越远转得越多,到 {@link #LOOK_REACH} 个头高处转满。
     *
     * @param dx 鼠标减头心的横向偏移(向右为正)
     * @param dy 鼠标减头心的纵向偏移(向下为正)
     */
    public static Look lookAt(float dx, float dy, float headSize) {
        float reach = headSize * LOOK_REACH;
        return new Look(clamp(dx / reach) * LOOK_YAW_MAX, -clamp(dy / reach) * LOOK_PITCH_MAX);
    }

    private static float clamp(float v) {
        return v < -1f ? -1f : (v > 1f ? 1f : v);
    }
}
