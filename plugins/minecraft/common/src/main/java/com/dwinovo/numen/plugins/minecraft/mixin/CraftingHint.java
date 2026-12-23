package com.dwinovo.numen.plugins.minecraft.mixin;

import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;

/**
 * 这一趟结果槽重算要优先出的那条配方。本代原版的 {@code CraftingMenu.slotChangedCraftingGrid} 不收提示配方,只在
 * {@link VanillaAccessImpl#recomputeCraftingResult} 调它的那一趟里由这里递进去,
 * {@link com.dwinovo.numen.plugins.minecraft.mixin.inject.CraftingMenuHintMixin} 读;别的重算读到的是空,原版照旧。
 */
public final class CraftingHint {

    private static final ThreadLocal<RecipeHolder<CraftingRecipe>> CURRENT = new ThreadLocal<>();

    private CraftingHint() {}

    /** 带着 {@code hint} 跑一趟重算。 */
    static void with(RecipeHolder<CraftingRecipe> hint, Runnable recompute) {
        CURRENT.set(hint);
        try {
            recompute.run();
        } finally {
            CURRENT.remove();
        }
    }

    public static RecipeHolder<CraftingRecipe> current() {
        return CURRENT.get();
    }
}
