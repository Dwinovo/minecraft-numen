package com.dwinovo.numen.api.mixin.inject;

import com.dwinovo.numen.api.platform.ServerLifecycle;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 世界存了一次盘:自动存盘、{@code /save-all}、关服时的存盘都走 {@code saveAllChunks},这里在它返回时告诉 {@link ServerLifecycle}
 * ({@code onSaved})。NeoForge 有按维度各发一次的存盘事件、Fabric 没有,而这一处两边都在、一次存盘只触发一次,所以挂在这里,不分加载器。
 * 只在返回处读,不改它的任何东西,和别的模组挂在同一个方法上的注入互不妨碍。
 */
@Mixin(MinecraftServer.class)
public abstract class MinecraftServerSaveMixin {

    @Inject(method = "saveAllChunks(ZZZ)Z", at = @At("RETURN"))
    private void numen$afterWorldSaved(boolean suppressLog, boolean flush, boolean forced, CallbackInfoReturnable<Boolean> cir) {
        ServerLifecycle.fireSaved((MinecraftServer) (Object) this);
    }
}
