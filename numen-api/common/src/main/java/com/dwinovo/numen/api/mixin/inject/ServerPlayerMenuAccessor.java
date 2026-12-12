package com.dwinovo.numen.api.mixin.inject;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * 给一位玩家开一个不走菜单类型登记的容器要用的三样,原版开马的背包({@code openHorseInventory})用的就是它们:
 * 占下一个容器编号、读这个编号、把容器接上同步。
 */
@Mixin(ServerPlayer.class)
public interface ServerPlayerMenuAccessor {

    @Invoker("nextContainerCounter")
    void numen$nextContainerCounter();

    @Accessor("containerCounter")
    int numen$containerCounter();

    @Invoker("initMenu")
    void numen$initMenu(AbstractContainerMenu menu);
}
