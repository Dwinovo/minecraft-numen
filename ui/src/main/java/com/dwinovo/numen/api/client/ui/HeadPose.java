package com.dwinovo.numen.api.client.ui;

/**
 * 立方体头此刻的姿态:绕横轴的俯仰(正为抬头)、绕竖轴的转向(正为朝右,度)、缩放、竖直方向的位移(头边长的倍数,向下为正)。
 * 由 {@link HeadMotion} 逐帧算出,画布按它摆这六个面。
 */
public record HeadPose(float pitchDeg, float yawDeg, float scale, float lift) {

    /** 正面朝前、原大小、不偏移。 */
    public static final HeadPose FRONT = new HeadPose(0f, 0f, 1f, 0f);
}
