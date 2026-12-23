package com.dwinovo.numen.plugins.minecraft.platform;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.inventory.ResultContainer;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.server.level.ServerLevel;

/**
 * 内容要读、要调的几处原版私有成员。私有成员怎么够得着是平台的事(模组用 Mixin 访问器,Fabric 生产环境是中间名,
 * 不能按 Mojang 名反射),内容只说她要干什么。
 */
public interface IVanillaAccess {

    /** 鱼上钩的倒计时:有鱼咬着的那一小段里大于 0,这时收线才有东西;说浮漂怎样了的回答者读它。 */
    int biteCountdown(FishingHook hook);

    /** 掉落物还要过几刻才让人捡(刚掉下来的东西有一小段冷却)。 */
    int pickupDelay(ItemEntity item);

    /**
     * 按当前格局重算合成结果槽,当场生效。它是结果槽唯一的写入处;原版的 {@code slotsChanged} 只是触发器,
     * 可被覆写成之后再算(FastWorkbench 一类),所以摆完格子要直接要这趟计算。{@code hint} 是优先的那条配方:
     * 料相同的配方不止一条时出它。
     */
    void recomputeCraftingResult(AbstractContainerMenu menu, ServerLevel level, Player player, CraftingContainer grid,
                                 ResultContainer result, RecipeHolder<CraftingRecipe> hint);
}
