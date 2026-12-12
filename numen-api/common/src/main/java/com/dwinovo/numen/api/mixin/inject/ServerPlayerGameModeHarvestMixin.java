package com.dwinovo.numen.api.mixin.inject;

import com.dwinovo.numen.api.entity.Harvest;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 玩家的手挖碎一格的那一段:原版不论秒破、累着进度挖碎还是服务端延迟落地(在她自己的玩家刻里,不在挖掘任务的刻里),都经
 * {@code destroyBlock};这一段里生成的掉落物是这一挖的,结束时交给 {@link Harvest} 记下。原版没有"谁的手挖碎了这一格、
 * 掉了什么"的事件,NeoForge 的掉落事件 Fabric 没有,common 不按加载器分支,所以挂在两边共有的这一处。
 *
 * <p>这一代没有包住整个方法的注入,开头记下开始、每个出口记下结束。
 */
@Mixin(ServerPlayerGameMode.class)
public abstract class ServerPlayerGameModeHarvestMixin {

    @Shadow
    @Final
    protected ServerPlayer player;

    @Inject(method = "destroyBlock", at = @At("HEAD"))
    private void numen$breakStarts(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        Harvest.breakStarts(player);
    }

    @Inject(method = "destroyBlock", at = @At("RETURN"))
    private void numen$breakEnds(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        Harvest.breakEnds();
    }
}
