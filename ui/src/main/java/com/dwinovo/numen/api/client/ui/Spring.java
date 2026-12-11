package com.dwinovo.numen.api.client.ui;

/**
 * 一根弹簧:位置 {@link #x}、速度 {@link #v}、目标 {@link #target}、刚度、阻尼。头像的转向、缩放、浮动都用它,
 * 到点时带一点过冲,比缓动曲线多一分"啵"的弹性。纯函数式推进,时间由调用方注入。
 */
public final class Spring {

    public float x;
    public float target;
    public float v;
    public float stiffness;
    public float damping;

    public Spring(float at, float stiffness, float damping) {
        this.x = at;
        this.target = at;
        this.stiffness = stiffness;
        this.damping = damping;
    }

    /** 推进 {@code dt} 秒。半隐式欧拉:先更新速度再用新速度挪位置,大步长下也不发散。减少动效时直接到位。 */
    public void step(float dt, boolean reducedMotion) {
        if (reducedMotion) {
            x = target;
            v = 0f;
            return;
        }
        float a = stiffness * (target - x) - damping * v;
        v += a * dt;
        x += v * dt;
    }

    /** 到位:离目标和速度都小到看不出。 */
    public boolean settled(float posEps, float velEps) {
        return Math.abs(target - x) < posEps && Math.abs(v) < velEps;
    }

    /** 直接放在 {@code value},目标也是它,速度清零。 */
    public void snap(float value) {
        x = value;
        target = value;
        v = 0f;
    }
}
