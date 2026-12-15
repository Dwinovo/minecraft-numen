package com.dwinovo.numen.api.sdk;

/**
 * 倒计时的值怎么给模型看:回答者交的是剩下的刻数(游戏自己的单位),写进结果的是整秒。声明在 {@link Countdown}(record 的组件)与
 * {@code Describer.Builder#countdownField}(逐个字段声明的写法),换算只有这一处,所以效果还剩几秒、炉子还烧几秒、模组的冷却是同一个口径。
 */
public final class Countdowns {

    private Countdowns() {}

    /** 一秒几刻。 */
    private static final int TICKS_PER_SECOND = 20;

    /** 剩下的刻数换成整秒,往上取整:还剩一刻也写 1 秒,不写成"没了";已经过了头的写 0。 */
    public static int seconds(int ticks) {
        return Math.max(0, ticks + TICKS_PER_SECOND - 1) / TICKS_PER_SECOND;
    }
}
