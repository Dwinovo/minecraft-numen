package com.dwinovo.numen.plugins.minecraft.mixin.inject;

import com.dwinovo.numen.plugins.minecraft.mixin.CraftingHint;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import net.minecraft.world.Container;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Optional;

/**
 * 重算结果槽时优先出提示的那条配方:料摆得出它就是它,否则照原版按格局查。提示只在我们自己调的那一趟里有(见
 * {@link CraftingHint})。
 */
@Mixin(CraftingMenu.class)
public abstract class CraftingMenuHintMixin {

    @WrapOperation(method = "slotChangedCraftingGrid", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/crafting/RecipeManager;getRecipeFor(Lnet/minecraft/world/item/crafting/RecipeType;"
                    + "Lnet/minecraft/world/Container;Lnet/minecraft/world/level/Level;)Ljava/util/Optional;"))
    private static Optional<RecipeHolder<CraftingRecipe>> numen$preferHint(
            RecipeManager manager, RecipeType<CraftingRecipe> type, Container grid, Level level,
            Operation<Optional<RecipeHolder<CraftingRecipe>>> original) {
        RecipeHolder<CraftingRecipe> hint = CraftingHint.current();
        if (hint != null && grid instanceof CraftingContainer cells && hint.value().matches(cells, level)) {
            return Optional.of(hint);
        }
        return original.call(manager, type, grid, level);
    }
}
