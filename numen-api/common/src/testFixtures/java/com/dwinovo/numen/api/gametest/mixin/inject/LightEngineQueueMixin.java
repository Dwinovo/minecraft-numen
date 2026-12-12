package com.dwinovo.numen.api.gametest.mixin.inject;

import com.dwinovo.numen.api.gametest.LightEngineQueue;
import com.mojang.datafixers.util.Pair;
import it.unimi.dsi.fastutil.objects.ObjectList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.server.level.ThreadedLevelLightEngine;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * 光照引擎的所有任务(放方块、清场地、区块加载排给它的更新)都经 {@code addTask} 排给光照线程,线程把它们按批跑完,
 * 跑完一批再算光、清掉"已排"标记。这里在入口数一下排进去还没跑的任务,和线程自己的"已排、有待跑的任务、有待算的光"
 * 三个状态合起来就是"算完了"。
 */
@Mixin(ThreadedLevelLightEngine.class)
public abstract class LightEngineQueueMixin implements LightEngineQueue {

    @Shadow
    @Final
    private ObjectList<Pair<?, Runnable>> lightTasks;

    @Shadow
    @Final
    private AtomicBoolean scheduled;

    @Unique
    private final AtomicInteger numen$queued = new AtomicInteger();

    /** 带任务类型与优先级的那个重载是所有排任务的路都要经过的一处;任务类型枚举是包私有的,只在描述符里写。 */
    @ModifyVariable(method = "addTask(IILjava/util/function/IntSupplier;"
            + "Lnet/minecraft/server/level/ThreadedLevelLightEngine$TaskType;Ljava/lang/Runnable;)V",
            at = @At("HEAD"), argsOnly = true)
    private Runnable numen$counted(Runnable task) {
        numen$queued.incrementAndGet();
        return () -> {
            try {
                task.run();
            } finally {
                numen$queued.decrementAndGet();
            }
        };
    }

    @Override
    public boolean numen$settled() {
        return numen$queued.get() == 0 && !scheduled.get() && lightTasks.isEmpty()
                && !((ThreadedLevelLightEngine) (Object) this).hasLightWork();
    }
}
