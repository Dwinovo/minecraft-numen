package com.dwinovo.numen.plugins.minecraft.tools;

import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.crafting.display.StonecutterRecipeDisplay;
import net.minecraft.world.item.crafting.display.SlotDisplay;
import net.minecraft.world.item.crafting.display.RecipeDisplay;
import net.minecraft.world.item.crafting.RecipeBookCategory;
import net.minecraft.world.item.crafting.RecipeBookCategories;
import net.minecraft.world.item.crafting.PlacementInfo;
import net.minecraft.resources.ResourceKey;
import net.minecraft.core.registries.Registries;
import com.dwinovo.numen.api.knowledge.RecipePage;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.item.crafting.SmithingTransformRecipe;
import net.minecraft.world.level.Level;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * 配方书对原版以外的配方类型的读法:只靠 {@link Recipe} 接口。模组的机器配方是一个原版不认识的类,这里用同样的东西顶它——不属于
 * 合成、烧炼、切石、锻造任何一族的 {@code Recipe} 实现(类型 id 借原版注册表里已有的一个,单测里注册表已冻结,没法再登记新的)。
 */
@Tag("mc")
class RecipeBookTest {

    private static boolean booted;

    @BeforeAll
    static void boot() {
        try {
            net.minecraft.SharedConstants.tryDetectVersion();
            net.minecraft.server.Bootstrap.bootStrap();
            booted = true;
        } catch (Throwable t) {
            booted = false;
        }
    }

    /** 没人为合成格造过的配方:一个类别、几样料、一件产物(经展示交出,原版配方书也这样读)。 */
    private record Machine(List<Ingredient> ings, ItemStack result) implements Recipe<SingleRecipeInput> {
        @Override public boolean matches(SingleRecipeInput input, Level level) { return false; }
        @Override public ItemStack assemble(SingleRecipeInput input) { return result; }
        @Override public boolean showNotification() { return true; }
        @Override public String group() { return ""; }
        @Override public PlacementInfo placementInfo() { return ings == null ? null : PlacementInfo.create(ings); }
        @Override public List<RecipeDisplay> display() {
            return List.of(new StonecutterRecipeDisplay(SlotDisplay.Empty.INSTANCE, new SlotDisplay.ItemStackSlotDisplay(ItemStackTemplate.fromNonEmptyStack(result)),
                    SlotDisplay.Empty.INSTANCE));
        }
        @Override public RecipeBookCategory recipeBookCategory() { return RecipeBookCategories.STONECUTTER; }
        @Override public RecipeSerializer<? extends Recipe<SingleRecipeInput>> getSerializer() { return null; }
        @Override public RecipeType<? extends Recipe<SingleRecipeInput>> getType() { return RecipeType.STONECUTTING; }
    }

    private static RecipeHolder<?> holder(String id, Recipe<?> recipe) {
        return new RecipeHolder<>(ResourceKey.create(Registries.RECIPE, Identifier.parse("gametest:" + id)), recipe);
    }

    private static Machine machine(ItemStack result, Ingredient... in) {
        return new Machine(List.of(in), result);
    }

    private static RecipePage collect(List<RecipeHolder<?>> holders, java.util.function.BiPredicate<Recipe<?>, ItemStack> wanted) {
        return RecipeBook.collect(null, holders, RegistryAccess.EMPTY, wanted, (h, r, res) -> {
            throw new AssertionError("no crafting recipe in this list");
        });
    }

    /** 不认识的类别也读得出:配方 id、类别、产物与件数、每一样输入。 */
    @Test
    void anUnknownKindOfRecipeGivesTypeInputsAndProduct() {
        assumeTrue(booted, "Minecraft 引导不可用,跳过配方书钉桩");
        List<RecipeHolder<?>> all = List.of(
                holder("press", machine(new ItemStack(Items.IRON_NUGGET, 9), Ingredient.of(Items.IRON_INGOT))),
                holder("other", machine(new ItemStack(Items.GOLD_NUGGET), Ingredient.of(Items.GOLD_INGOT))));

        RecipePage found = collect(all, (r, result) -> result.getItem() == Items.IRON_NUGGET);

        assertEquals(1, found.recipes().size());
        com.dwinovo.numen.api.knowledge.Recipe row = found.recipes().get(0);
        assertEquals(Optional.of("gametest:press"), row.id());
        assertEquals("minecraft:stonecutting", row.category());
        assertEquals("minecraft:iron_nugget", row.item());
        assertEquals(9, row.makes());
        assertEquals(List.of("minecraft:iron_ingot"), row.ingredients());
        assertEquals(Optional.empty(), found.omitted());
    }

    /** 按输入找:有这样东西当料的才列出,产物不论。 */
    @Test
    void usesFindsTheRecipesThatTakeTheItem() {
        assumeTrue(booted, "Minecraft 引导不可用,跳过配方书钉桩");
        List<RecipeHolder<?>> all = List.of(
                holder("a", machine(new ItemStack(Items.STICK), Ingredient.of(Items.COAL), Ingredient.of(Items.IRON_INGOT))),
                holder("b", machine(new ItemStack(Items.STICK), Ingredient.of(Items.GOLD_INGOT))));
        ItemStack iron = new ItemStack(Items.IRON_INGOT);

        RecipePage found = collect(all, (r, result) -> RecipeBook.takes(r, iron));

        assertEquals(List.of("gametest:a"), found.recipes().stream().map(r -> r.id().orElseThrow()).toList());
        assertEquals(List.of("minecraft:coal", "minecraft:iron_ingot"), found.recipes().get(0).ingredients());
    }

    /** 一条坏配方(输入表为 null、产出为 null)只丢它自己,别的照常列出。 */
    @Test
    void aBrokenRecipeOnlyDropsItself() {
        assumeTrue(booted, "Minecraft 引导不可用,跳过配方书钉桩");
        List<RecipeHolder<?>> all = List.of(
                holder("no_inputs", new Machine(null, new ItemStack(Items.STICK))),
                holder("no_result", new Machine(List.of(Ingredient.of(Items.COAL)), null)),
                holder("fine", machine(new ItemStack(Items.STICK), Ingredient.of(Items.COAL))));

        RecipePage found = collect(all, (r, result) -> true);

        assertEquals(List.of("gametest:fine"), found.recipes().stream().map(r -> r.id().orElseThrow()).toList());
    }

    /** 条数封顶,超出的数如实说。 */
    @Test
    void theListIsCappedAndSaysHowManyMore() {
        assumeTrue(booted, "Minecraft 引导不可用,跳过配方书钉桩");
        List<RecipeHolder<?>> all = new ArrayList<>();
        for (int i = 0; i < RecipeBook.MAX_RECIPES + 5; i++) {
            all.add(holder("r" + i, machine(new ItemStack(Items.STICK), Ingredient.of(Items.COAL))));
        }

        RecipePage found = collect(all, (r, result) -> true);

        assertEquals(RecipeBook.MAX_RECIPES, found.recipes().size());
        assertEquals(Optional.of(5), found.omitted());
    }

    /** 一类料很大时只列前几种,说还有几种;小的原样列全。 */
    @Test
    void aBigIngredientIsListedShortAndSaysHowManyMore() {
        assumeTrue(booted, "Minecraft 引导不可用,跳过配方书钉桩");
        assertEquals("any[minecraft:stone, minecraft:dirt, minecraft:coal, minecraft:iron_ingot]",
                RecipeBook.describeIngredient(null, Ingredient.of(Items.STONE, Items.DIRT, Items.COAL, Items.IRON_INGOT)));
        String big = RecipeBook.describeIngredient(null, Ingredient.of(Items.STONE, Items.DIRT, Items.COAL, Items.IRON_INGOT,
                Items.GOLD_INGOT, Items.STICK, Items.BOWL, Items.APPLE, Items.BREAD, Items.CLAY_BALL));
        assertTrue(big.endsWith(", +2 more]"), big);
        assertFalse(big.contains("bread"), big);
    }

    /** 名字的末尾一样不等于随便哪种都行:绿宝石块与钻石块照样一一列出来。 */
    @Test
    void itemsThatOnlyShareTheEndOfTheirNameAreListed() {
        assumeTrue(booted, "Minecraft 引导不可用,跳过配方书钉桩");
        assertEquals("any[minecraft:emerald_block, minecraft:diamond_block]",
                RecipeBook.describeIngredient(null, Ingredient.of(Items.EMERALD_BLOCK, Items.DIAMOND_BLOCK)));
    }

    /** 收一个标签的一格说的是那个标签。单测里没有数据包,标签是空的,例子由 GameTest 看。 */
    @Test
    void aTagIngredientIsNamedByItsTag() {
        assumeTrue(booted, "Minecraft 引导不可用,跳过配方书钉桩");
        // 标签的内容来自数据包,单测里不装数据包:照原版装标签的那条路(prepareTagReload)绑上一小撮
        net.minecraft.core.registries.BuiltInRegistries.ITEM.prepareTagReload(new net.minecraft.tags.TagLoader.LoadResult<>(
                net.minecraft.core.registries.Registries.ITEM, java.util.Map.of(net.minecraft.tags.ItemTags.PLANKS,
                java.util.List.of(net.minecraft.core.registries.BuiltInRegistries.ITEM.wrapAsHolder(
                        net.minecraft.world.item.Items.OAK_PLANKS),
                        net.minecraft.core.registries.BuiltInRegistries.ITEM.wrapAsHolder(
                        net.minecraft.world.item.Items.SPRUCE_PLANKS))))).apply();
        String planks = RecipeBook.describeIngredient(null, Ingredient.of(
                net.minecraft.core.registries.BuiltInRegistries.ITEM.getOrThrow(net.minecraft.tags.ItemTags.PLANKS)));
        assertTrue(planks.startsWith("#minecraft:planks["), planks);
    }

    /** 锻造配方不列输入,但按输入找时看它的三个槽认不认这样东西;产物是配方展示的产出。 */
    @Test
    void aSmithingRecipeIsFoundByItsInputSlotsAndByItsProduct() {
        assumeTrue(booted, "Minecraft 引导不可用,跳过配方书钉桩");
        List<RecipeHolder<?>> all = List.of(holder("upgrade", new SmithingTransformRecipe(new Recipe.CommonInfo(true),
                Optional.of(Ingredient.of(Items.NETHERITE_UPGRADE_SMITHING_TEMPLATE)), Ingredient.of(Items.DIAMOND_PICKAXE),
                Optional.of(Ingredient.of(Items.NETHERITE_INGOT)), new ItemStackTemplate(Items.NETHERITE_PICKAXE))));
        ItemStack ingot = new ItemStack(Items.NETHERITE_INGOT);

        RecipePage byInput = collect(all, (r, result) -> RecipeBook.takes(r, ingot));
        RecipePage byProduct = collect(all, (r, result) -> result.getItem() == Items.NETHERITE_PICKAXE);

        assertEquals(1, byInput.recipes().size());
        assertEquals("minecraft:smithing", byInput.recipes().get(0).category());
        assertEquals("minecraft:netherite_pickaxe", byInput.recipes().get(0).item());
        assertEquals(1, byProduct.recipes().size());
    }
}
