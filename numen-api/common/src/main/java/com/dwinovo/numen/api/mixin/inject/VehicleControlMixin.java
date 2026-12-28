package com.dwinovo.numen.api.mixin.inject;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * 她驾驶的载具由服务端来动。原版把玩家驾驶的载具交给那位玩家的客户端:服务端上的船每刻把速度清零、骑乘生物不走
 * {@code travelRidden} 的移动,都在等客户端的移动包;她没有客户端,那个包不会来。所以驾驶的是她时,"这一端管不管它的移动"
 * 与没有玩家驾驶的实体同一个答案({@code isEffectiveAi}:服务端管),浮力、摩擦、移动整条物理链照常跑。
 *
 * <p>只回答载具归谁动这一问。她自己是不是本机玩家({@code Player.isLocalPlayer})照原版答不是:别的模组拿它判断
 * "这里是不是客户端",答是就会在专用服上加载客户端的类。
 *
 * <p>改的是返回值,与别的模组在这个方法上的改动依次生效;驾驶的不是她就原样交回。
 */
@Mixin(Entity.class)
public abstract class VehicleControlMixin {

    @Shadow
    public abstract LivingEntity getControllingPassenger();

    @Shadow
    public abstract boolean isEffectiveAi();

    @ModifyReturnValue(method = "isControlledByLocalInstance", at = @At("RETURN"))
    private boolean numen$serverMovesWhatSheDrives(boolean original) {
        return getControllingPassenger() instanceof NumenPlayer ? isEffectiveAi() : original;
    }
}
