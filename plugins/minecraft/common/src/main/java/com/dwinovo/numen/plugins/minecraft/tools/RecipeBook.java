package com.dwinovo.numen.plugins.minecraft.tools;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.entity.StackLabel;
import com.dwinovo.numen.api.knowledge.RecipePage;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackLinkedSet;
import net.minecraft.world.item.crafting.AbstractCookingRecipe;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SmithingRecipe;
import net.minecraft.world.item.crafting.StonecutterRecipe;
import net.minecraft.world.item.crafting.display.SlotDisplay;
import net.minecraft.world.item.crafting.display.SlotDisplayContext;
import net.minecraft.util.context.ContextMap;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.BiPredicate;

/**
 * 配方书:原版配方表里每一种配方类型的配方,像 JEI 的一页({@code minecraft.recipes}、{@code minecraft.uses})。读法只靠原版的
 * {@link Recipe} 接口,所以任何模组的配方类型都读得到:认识的几种(合成、烧炼、切石、锻造)有完整描述,其余给出类型、输入与产物。
 * 合成配方的事实(装得下的最小的格、照她背着的还缺什么)与合成时查的同一处读({@link CraftOps})。
 */
public final class RecipeBook {

    /** 一次交回的配方条数上限:答复要装进脚本与大模型的上下文;超出的条数在 {@link RecipePage#omitted} 里如实说。 */
    public static final int MAX_RECIPES = 40;

    /** 能用几种东西的一格最多列出几种,其余记一个数。 */
    private static final int MAX_LISTED_ITEMS = 8;

    /** 收一个标签的一格,标签名已经说明是哪一类,只举这么多个例子。 */
    private static final int TAG_EXAMPLES = 1;

    private RecipeBook() {}

    /** 做这样东西的每一条配方,每个类别;找不到就是空表(它靠挖或交易得来,不是做出来的)。 */
    public static RecipePage recipesFor(Item target, NumenPlayer self) {
        return collect(self, (recipe, result) -> result.getItem() == target);
    }

    /** 拿这样东西当输入的每一条配方:标签展开后的输入里有它(锻造看三个槽认不认它)。 */
    public static RecipePage usesOf(Item input, NumenPlayer self) {
        ItemStack probe = new ItemStack(input);
        return collect(self, (recipe, result) -> takes(recipe, probe));
    }

    /**
     * 配方类型的名字,即 {@link com.dwinovo.numen.api.knowledge.Recipe#category}:登记了的是它在注册表里的名字;模组也可以不登记
     * (比如用 {@code RecipeType.simple} 造出、没进注册表),那就是类型自己报的名字,{@code simple} 造的类型报的就是它的 id。
     */
    public static String categoryOf(Recipe<?> recipe) {
        net.minecraft.resources.Identifier key = BuiltInRegistries.RECIPE_TYPE.getKey(recipe.getType());
        return key != null ? key.toString() : recipe.getType().toString();
    }

    /**
     * 在合成格里做的配方:类型是原版的合成。模组机器的配方也可以实现 {@code CraftingRecipe}(类型是它自己的),那不是在合成格里做的,
     * 照别的类型只给类型、输入与产物。配方书描述合成配方与 {@code minecraft.craft} 认合成配方,都问这一处。
     */
    static boolean isCrafting(Recipe<?> recipe) {
        return recipe instanceof CraftingRecipe && recipe.getType() == RecipeType.CRAFTING;
    }

    static boolean takes(Recipe<?> recipe, ItemStack stack) {
        if (recipe instanceof SmithingRecipe sm) {
            return Ingredient.testOptionalIngredient(sm.templateIngredient(), stack)
                    || sm.baseIngredient().test(stack)
                    || Ingredient.testOptionalIngredient(sm.additionIngredient(), stack);
        }
        for (Ingredient ing : recipe.placementInfo().ingredients()) {
            if (ing.test(stack)) {
                return true;
            }
        }
        return false;
    }

    private static RecipePage collect(NumenPlayer self, BiPredicate<Recipe<?>, ItemStack> wanted) {
        ServerLevel level = self.level();
        return collect(self, level.recipeAccess().getRecipes(), level.registryAccess(), wanted,
                (holder, recipe, result) -> CraftOps.recipe(holder, recipe, result, self));
    }

    /** 合成配方的那一行:装得下的格、还缺什么要看她背着什么,所以由调用方给。 */
    interface CraftingRow {
        com.dwinovo.numen.api.knowledge.Recipe of(RecipeHolder<?> holder, CraftingRecipe recipe, ItemStack result);
    }

    /** 从这些配方里挑出 {@code wanted} 要的,每条描述成一行;一条坏配方只丢它自己。 */
    static RecipePage collect(NumenPlayer self, Iterable<? extends RecipeHolder<?>> holders,
                         RegistryAccess registries, BiPredicate<Recipe<?>, ItemStack> wanted, CraftingRow crafting) {
        List<com.dwinovo.numen.api.knowledge.Recipe> described = new ArrayList<>();
        List<com.dwinovo.numen.api.knowledge.Recipe> skeletons = new ArrayList<>();
        for (RecipeHolder<?> holder : holders) {
            // 每条配方自成一格:整合包里一条坏配方(产出为 null、输入表为 null)只丢它自己,绝不让它杀掉整个查询。见 RecipeProbe。
            try {
                Recipe<?> r = holder.value();
                ItemStack result = RecipeProbe.resultOf(r, registries);
                // 合成里产出依赖输入的配方(烟花、镶零件的装备)静态描述答不了;锻造配方在原版里一律标 special,不是这个意思
                if ((isCrafting(r) && r.isSpecial()) || result.isEmpty()
                        || !RecipeProbe.usableIngredients(r) || !wanted.test(r, result)) {
                    continue;
                }
                if (r instanceof CraftingRecipe cr && isCrafting(r)) {
                    // 摆不进格的(静态清单是空的)同样是产出依赖输入的那种
                    if (cr.placementInfo().isImpossibleToPlace()) {
                        continue;
                    }
                    described.add(crafting.of(holder, cr, result));
                } else if (r instanceof AbstractCookingRecipe cook) {
                    described.add(row(holder, r, result, List.of(describeIngredient(self, cook.input())),
                            Optional.of(cook.cookingTime())));
                } else if (r instanceof StonecutterRecipe sc) {
                    described.add(row(holder, r, result, List.of(describeIngredient(self, sc.input())),
                            Optional.empty()));
                } else if (r instanceof SmithingRecipe) {
                    described.add(row(holder, r, result, List.of(), Optional.empty()));
                } else {
                    skeletons.add(row(holder, r, result, r.placementInfo().ingredients().stream().filter(i -> !i.isEmpty())
                            .map(ing -> describeIngredient(self, ing)).toList(), Optional.empty()));
                }
            } catch (RuntimeException broken) {
                com.dwinovo.numen.plugins.minecraft.Constants.LOG.debug(
                        "[numen-recipe] recipe {} is broken, skipped: {}", holder.id(), broken.toString());
            }
        }
        described.addAll(skeletons);
        int omitted = Math.max(0, described.size() - MAX_RECIPES);
        return new RecipePage(described.subList(0, described.size() - omitted),
                omitted == 0 ? Optional.empty() : Optional.of(omitted));
    }

    /** 不在合成格里做的一条配方(合成配方的那一行由 {@link CraftOps#recipe} 出)。 */
    private static com.dwinovo.numen.api.knowledge.Recipe row(RecipeHolder<?> holder, Recipe<?> recipe, ItemStack result,
                                                          List<String> ingredients, Optional<Integer> ticks) {
        return new com.dwinovo.numen.api.knowledge.Recipe(Optional.of(holder.id().identifier().toString()), categoryOf(recipe),
                Optional.empty(), BuiltInRegistries.ITEM.getKey(result.getItem()).toString(), result.getCount(),
                List.of(), ingredients, List.of(), Optional.empty(), Optional.empty(), ticks);
    }

    /**
     * 一格料的叫法:只收一种东西就是那一种,收一个标签写成 {@code #minecraft:planks[minecraft:oak_planks, +10 more]},不然把收的
     * 每一种列出来({@code any[...]},超过 {@link #MAX_LISTED_ITEMS} 种记下还有几种)。每一种都写成 {@link StackLabel} 的那句话,
     * 所以配方要的附魔、药水说得出来。合成缺料时说缺什么用的是同一套叫法。
     */
    static String describeIngredient(NumenPlayer self, Ingredient ing) {
        java.util.Set<ItemStack> takes = ItemStackLinkedSet.createTypeAndComponentsSet();
        takes.addAll(acceptedBy(self, ing));
        if (takes.size() == 1) {
            return StackLabel.of(self, takes.iterator().next());
        }
        Optional<String> tag = tagOf(ing);
        int listed = tag.isPresent() ? TAG_EXAMPLES : MAX_LISTED_ITEMS;
        List<String> names = new ArrayList<>(takes.stream().limit(listed).map(stack -> StackLabel.of(self, stack))
                .distinct().toList());
        if (takes.size() > listed) {
            names.add("+" + (takes.size() - listed) + " more");
        }
        return tag.map(id -> "#" + id).orElse("any") + "[" + String.join(", ", names) + "]";
    }

    /**
     * 这一格收的每一叠,组件按配方要的样子:问它在配方书里的展示(自定义配料的附魔、药水也在上面)。标签要靠注册表展开,
     * 单测里没有她,也就没有注册表。
     */
    private static List<ItemStack> acceptedBy(NumenPlayer self, Ingredient ing) {
        ContextMap.Builder context = ContextMap.builder();
        if (self != null) {
            context.set(SlotDisplayContext.REGISTRIES, self.level().registryAccess());
        }
        return ing.display().resolveForStacks(context.buildAndValidate(SlotDisplayContext.CONTEXT));
    }

    /** 这一格收的正好是一个标签时那个标签的 id:标签配料的展示就是那个标签,各加载器相同。 */
    private static Optional<String> tagOf(Ingredient ing) {
        return ing.display() instanceof SlotDisplay.TagSlotDisplay written
                ? written.tag().unwrapKey().map(key -> key.location().toString())
                : Optional.empty();
    }
}
