package com.dwinovo.numen.plugins.polymorph;

import com.dwinovo.numen.api.NumenPlugins;
import com.dwinovo.numen.api.Questions;
import com.illusivesoulworks.polymorph.api.PolymorphApi;
import com.illusivesoulworks.polymorph.api.common.capability.IPlayerRecipeData;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;

/**
 * Polymorph 联动:装了它,料相同的几条配方里格子出哪一条看玩家选了哪条。她没有那个按钮可点,这里替她选
 * ({@link Questions#GRID_RECIPE}),走的是玩家点按钮时服务端的同一条路:记下选择,再让界面重算。不加函数、不加事件。
 *
 * <p>装没装 Polymorph 由 {@code Builtin} 那道闸判断,判断为真才调 {@link #install}。
 */
public final class NumenPolymorph {

    private NumenPolymorph() {}

    /** 由 {@code Builtin} 在确认 Polymorph 在场后调用。合成发生在服务端,所以直接登记,不放进 onClient。 */
    public static void install() {
        NumenPlugins.register("polymorph", numen -> {
            numen.guide(PolymorphGuide.TEXT);
            numen.answer(Questions.GRID_RECIPE, "polymorph", NumenPolymorph::choose);
        });
    }

    private static Runnable choose(ServerPlayer body, AbstractContainerMenu menu, RecipeHolder<CraftingRecipe> recipe) {
        IPlayerRecipeData choice = PolymorphApi.common().getRecipeData(body).orElse(null);
        return choice == null ? null : () -> {
            choice.selectRecipe(recipe);
            menu.slotsChanged(body.getInventory());
        };
    }
}
