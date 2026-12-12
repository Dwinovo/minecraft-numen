package com.dwinovo.numen.plugins.minecraft.tools;

import net.minecraft.core.NonNullList;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.ShapedRecipe;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** 合成之前看这个格装不装得下这条配方:装不下就说要几乘几的格、去工作台合,不碰背包。 */
@Tag("mc")
class CraftOpsTest {

    @BeforeAll
    static void boot() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    /** 箱子那样的 3×3 有形配方。 */
    private static ShapedRecipe chest() {
        Ingredient p = Ingredient.of(Items.OAK_PLANKS);
        return new ShapedRecipe(new ResourceLocation("chest"), "", CraftingBookCategory.MISC, 3, 3,
                NonNullList.of(Ingredient.EMPTY, p, p, p, p, Ingredient.EMPTY, p, p, p, p), new ItemStack(Items.CHEST));
    }

    /** 不给工作台时用的是她自己的 2×2:箱子要 3×3,说去一张工作台合。 */
    @Test
    void aThreeByThreeRecipeInHerOwnGridSaysToCraftAtATable() {
        assertEquals("chest needs a 3x3 grid; this one is 2x2 — craft it at a crafting table: "
                + "minecraft.inv.craft(id, {at = cell}) (minecraft.inv.make finds one)",
                CraftOps.gridTooSmall(chest(), "chest", 2, 2));
    }

    @Test
    void aTableFitsIt() {
        assertNull(CraftOps.gridTooSmall(chest(), "chest", 3, 3));
    }
}
