package com.dwinovo.numen.api.client.render;

import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.Minecraft;

/**
 * 客户端此刻画进哪张画布:平时是主画布,离屏画(界面的 {@code Layer}、看一眼的画布)时是那张离屏的。原版没有"当前画布"
 * 这个全局状态,每次绘制都问自己的输出状态要画布({@code RenderStateShard.OutputStateShard.getRenderTarget}),
 * {@code MixinOutputStateShard} 在那一处换成这里给的那张;我们自己的四边形直接问这里。
 */
public final class OutputTarget {

    private static RenderTarget override;

    private OutputTarget() {}

    public static void set(RenderTarget target) {
        override = target;
    }

    /** 离屏画着时是它,否则是主画布。 */
    public static RenderTarget current() {
        return override != null ? override : Minecraft.getInstance().getMainRenderTarget();
    }

    /** 离屏画着时的那张;没有是 null。 */
    public static RenderTarget override() {
        return override;
    }
}
