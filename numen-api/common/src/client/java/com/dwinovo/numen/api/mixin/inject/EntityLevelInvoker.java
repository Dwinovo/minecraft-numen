package com.dwinovo.numen.api.mixin.inject;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * 看图(body 0015):客户端的 {@code RemotePlayer} 只能用客户端的真世界造,造出来后要换到只装那一份场景数据的假世界里,
 * 它问"旁边是什么"才问到场景。{@code Entity#setLevel} 是受保护的,只开一个调用口,不改任何原版逻辑。
 */
@Mixin(Entity.class)
public interface EntityLevelInvoker {

    @Invoker("setLevel")
    void numen$setLevel(Level level);
}
