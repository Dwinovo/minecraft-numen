package com.dwinovo.numen.api.client.render;

import com.mojang.blaze3d.pipeline.RenderTarget;

/**
 * 离屏画着时画进哪张画布(界面的 {@code Layer}、看一眼的画布)。原版的每种绘制类型开画前都把自己的画布绑回来
 * ({@code RenderStateShard.MAIN_TARGET} 绑主画布),字、色块、物品、区块层一冲出去就落回屏幕上;
 * {@code MixinRenderType} 在那一处把这里给的那张绑回去。我们自己的四边形直接画进当前绑着的画布。
 */
public final class OutputTarget {

    private static RenderTarget override;

    private OutputTarget() {}

    /** 之后的绘制落到这张离屏画布上;{@code null} 是不再离屏。绑哪张画布由调的人自己做,这里只记。 */
    public static void set(RenderTarget target) {
        override = target;
    }

    /** 离屏画着时的那张;没有是 null。 */
    public static RenderTarget override() {
        return override;
    }
}
