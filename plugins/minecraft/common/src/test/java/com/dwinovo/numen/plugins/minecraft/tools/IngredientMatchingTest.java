package com.dwinovo.numen.plugins.minecraft.tools;

import com.dwinovo.numen.api.entity.Stacks;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** 同一批配方共享库存，带不同标签的堆叠不能合在同一格。 */
@Tag("mc")
class IngredientMatchingTest {

    @BeforeAll
    static void boot() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    private static Stacks.Kind kind(ItemStack stack, int count) {
        return new Stacks.Kind(stack.copyWithCount(1), count);
    }

    /** 共享同一叠材料的配方(如 2 橡木板做木棍,想合 2 批):不能误判成 0,并应算出最大可行批次。 */
    @Test
    void sharedIngredientsDoNotReturnZero() {
        Ingredient planks = Ingredient.of(Items.OAK_PLANKS);
        List<Ingredient> sticksRecipe = List.of(planks, planks);

        assertEquals(1, CraftOps.feasibleBatch(sticksRecipe, List.of(kind(new ItemStack(Items.OAK_PLANKS), 2)), 2));
        assertEquals(2, CraftOps.feasibleBatch(sticksRecipe, List.of(kind(new ItemStack(Items.OAK_PLANKS), 4)), 3));
        assertEquals(0, CraftOps.feasibleBatch(sticksRecipe, List.of(kind(new ItemStack(Items.OAK_PLANKS), 1)), 1));
    }

    /** 交叠配方(一格要任意木板、一格只要橡木板)且各有 1 块:二分图匹配能找出 [白桦, 橡木] 分配。 */
    @Test
    void overlappingIngredientsUseBacktrackingMatching() {
        Ingredient anyPlank = Ingredient.of(Items.OAK_PLANKS, Items.BIRCH_PLANKS);
        Ingredient onlyOak = Ingredient.of(Items.OAK_PLANKS);
        List<Stacks.Kind> pool = List.of(
                kind(new ItemStack(Items.OAK_PLANKS), 1),
                kind(new ItemStack(Items.BIRCH_PLANKS), 1));

        assertEquals(1, CraftOps.feasibleBatch(List.of(anyPlank, onlyOak), pool, 1));
    }

    /** 不可堆叠物品即使有多份,单格上限仍为 1。 */
    @Test
    void respectsMaxStackSizeForBatch() {
        Ingredient milk = Ingredient.of(Items.MILK_BUCKET);
        assertEquals(1, CraftOps.feasibleBatch(List.of(milk), List.of(kind(new ItemStack(Items.MILK_BUCKET), 3)), 3));
    }

    /** 配方池按 NBT 区分堆叠种类:普通与带标签的木棍不能并成同一格,但在双格配方中可各占一格。 */
    @Test
    void respectsDistinctNbtStacksInBatchMatching() {
        ItemStack plain = new ItemStack(Items.STICK);
        ItemStack tagged = new ItemStack(Items.STICK);
        tagged.getOrCreateTag().putInt("numen_test_tag", 1);
        Ingredient stick = Ingredient.of(Items.STICK);

        List<Stacks.Kind> mixed = List.of(kind(plain, 1), kind(tagged, 1));
        assertEquals(1, CraftOps.feasibleBatch(List.of(stick), mixed, 2));
        assertEquals(1, CraftOps.feasibleBatch(List.of(stick, stick), mixed, 2));
        assertEquals(0, CraftOps.feasibleBatch(List.of(stick, stick), List.of(kind(plain, 1)), 1));
        assertFalse(CraftOps.missingFor(List.of(stick, stick), List.of(kind(plain, 1))).isEmpty());
    }

    /** Ingredient.getItems() 里出现重复 Item 时,missingFor 不能重复累计存量。 */
    @Test
    void missingForDoesNotDoubleCountDuplicateIngredientItems() {
        Ingredient dup = Ingredient.of(new ItemStack(Items.POTION), new ItemStack(Items.POTION));
        List<String> missing = CraftOps.missingFor(List.of(dup, dup), List.of(kind(new ItemStack(Items.POTION), 1)));
        assertEquals(List.of("2x potion (have 1)"), missing);
    }

    /** 存量合计极大时不能发生 int 溢出。 */
    @Test
    void feasibleBatchHandlesLargeCountsWithoutOverflow() {
        Ingredient planks = Ingredient.of(Items.OAK_PLANKS);
        List<Stacks.Kind> huge = List.of(
                kind(new ItemStack(Items.OAK_PLANKS), Integer.MAX_VALUE),
                kind(new ItemStack(Items.OAK_PLANKS), Integer.MAX_VALUE));
        assertEquals(64, CraftOps.feasibleBatch(List.of(planks, planks), huge, 64));
    }
}
