package com.dwinovo.numen.plugins.minecraft.tools;

import net.minecraft.resources.ResourceKey;
import net.minecraft.core.registries.Registries;
import com.dwinovo.numen.script.ApiError;
import com.dwinovo.numen.script.ErrorKind;
import com.dwinovo.numen.plugins.minecraft.PlayerInv;
import com.dwinovo.numen.api.entity.GridRecipe;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.entity.StackLabel;
import com.dwinovo.numen.api.entity.Stacks;
import com.dwinovo.numen.api.sdk.Doc;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.inventory.RecipeCraftingHolder;
import net.minecraft.world.inventory.ResultContainer;
import net.minecraft.world.inventory.ResultSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.util.Prediction;
import net.minecraft.world.item.component.SwingAnimation;
import com.dwinovo.numen.api.knowledge.Recipe;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.ShapedRecipe;

import com.dwinovo.numen.plugins.minecraft.platform.NumenServices;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * {@code minecraft.craft}: one craft in a crafting grid. {@link CraftPlan} says which of the things she carries goes
 * into each cell and how many; each cell is filled once, straight from her inventory slots, the way JEI's transfer
 * button does it. The result is taken from the live result slot one craft at a time, by the step vanilla itself runs
 * for a shift-click on it ({@code menu.quickMoveStack}), so recipe-unlock, stats, ingredient remainders (bucket back
 * from milk) and container-observing mods all see a normal player crafting — items never appear out of thin air.
 *
 * <p>The grid is the one of the menu the caller hands in: her own 2x2 ({@code inventoryMenu}), or the one a crafting
 * table opened inside the job that walks to it and closes it again ({@code minecraft.craft} with {@code at}).
 * Which recipe to use and finding a crafting table are the Lua module {@code minecraft.make}'s; the recipe facts it
 * decides with (the smallest grid a recipe fits, what she is short of) are read here, from the same plan the craft
 * lays out.
 */
public final class CraftOps {

    /** One call crafts at most this many times per cell: a full stack. */
    private static final int MAX_BATCH = 64;

    /** The clickable geometry of an open crafting surface. */
    private record Grid(int w, int h, int[] cells, int result) {}

    /** 合了一次:合出几件、现在背着几件、用掉什么、还回来什么(牛奶桶还回空桶这类)、没照要的合够是为什么。后两样没有就不写。 */
    @Doc("What one craft made.")
    public record Crafted(@Doc("How many it made.") int crafted,
                          @Doc("How many you carry now.") int carrying,
                          @Doc("What it used, 3x minecraft:oak_planks.") List<String> used,
                          @Doc("What the craft gave back, 3x minecraft:bucket from the milk in a cake; absent when nothing.")
                          Optional<List<String>> gotBack,
                          @Doc("Why it made fewer than you asked for; absent when you got them all.")
                          Optional<String> stopped) {}

    /**
     * {@code minecraft.craft}:在 {@code menu} 的合成格里照 {@code id} 那条配方合一次,至多合到 {@code want} 件。
     *
     * @param menu 合成格在哪个界面里:她自己的背包界面(2x2),或这件活右键工作台打开的那个
     */
    public static Crafted craft(Identifier id, int want, NumenPlayer self, AbstractContainerMenu menu) {
        ServerLevel level = self.level();
        RecipeHolder<CraftingRecipe> holder = named(id, level);
        CraftingRecipe recipe = holder.value();
        ItemStack result = RecipeProbe.resultOf(recipe, level.registryAccess());
        Item target = result.getItem();
        String name = BuiltInRegistries.ITEM.getKey(target).getPath();

        Grid grid = findGrid(menu);
        if (grid == null) {
            throw new ApiError(ErrorKind.FAILED, "it has no crafting grid to craft " + name + " in: craft at a "
                    + "crafting table", null);
        }
        List<Stacks.Kind> before = carried(self);
        List<Ingredient> ings = ingredientsOf(recipe);
        CraftPlan plan = CraftPlan.of(ings, before,
                Math.min(Math.ceilDiv(want, Math.max(1, result.getCount())), MAX_BATCH));
        enough(self, ings, name, before, plan);
        String tooSmall = gridTooSmall(recipe, name, grid.w(), grid.h());
        if (tooSmall != null) {
            throw new ApiError(ErrorKind.FAILED, tooSmall, null);
        }
        // 只在空的格里合:格里搁着的不是这次摆的,不拿、也不当料用
        List<ItemStack> lying = contents(cellSlots(menu, grid));
        if (!lying.isEmpty()) {
            throw new ApiError(ErrorKind.FAILED, "the crafting grid already holds "
                    + String.join(", ", lines(self, Stacks.kinds(lying))) + ", and a craft needs it empty", null);
        }

        if (!lay(menu, self, grid, cellsOf(recipe, grid.w()), plan)) {
            putBack(menu, self, grid);
            throw new ApiError(ErrorKind.FAILED, "couldn't lay " + name + " out in the grid: a cell took fewer "
                    + "items than the recipe needs", null);
        }
        int have0 = PlayerInv.count(self.getInventory(), target);
        String stopped = takeAll(menu, self, grid, holder, result, plan.times());
        // 收回格里剩的料之前数:料与成品可以是同一种物品
        int crafted = PlayerInv.count(self.getInventory(), target) - have0;
        List<Stacks.Kind> dropped = putBack(menu, self, grid);
        if (crafted <= 0) {
            throw new ApiError(ErrorKind.FAILED, "crafted no " + name + ": " + stopped
                    + ". The materials are back in your inventory", null);
        }

        // 用掉与还回来的:她现在背着的与合之前比(掉在脚边的没有用掉)
        List<Stacks.Kind> after = carried(self);
        List<String> used = lines(self, less(less(before, after), dropped));
        List<String> back = lines(self, less(after, before).stream().filter(kind -> !kind.sample().is(target)).toList());
        if (stopped == null && crafted < want) {
            CraftPlan next = CraftPlan.of(ings, after, 1);
            stopped = next.times() == 0 ? shortOf("more", missingFor(self, ings, after, next))
                    : "one craft makes only what a full stack in each cell gives, call again for the rest";
        }
        if (!dropped.isEmpty()) {
            stopped = (stopped == null ? "" : stopped + "; ") + String.join(", ", lines(self, dropped))
                    + " did not fit back into your inventory and dropped at your feet";
        }
        return new Crafted(crafted, PlayerInv.count(self.getInventory(), target), used,
                back.isEmpty() ? Optional.empty() : Optional.of(back), Optional.ofNullable(stopped));
    }

    /**
     * 走到工作台之前就判得了的:有没有这条合成配方、她背着的料够不够合一次。不够当场按缺料失败,数据里是缺的那几样;不碰任何格子。
     */
    public static void ready(Identifier id, NumenPlayer self) {
        ServerLevel level = self.level();
        CraftingRecipe recipe = named(id, level).value();
        List<Ingredient> ings = ingredientsOf(recipe);
        List<Stacks.Kind> carried = carried(self);
        enough(self, ings, BuiltInRegistries.ITEM.getKey(RecipeProbe.resultOf(recipe, level.registryAccess())
                .getItem()).getPath(), carried, CraftPlan.of(ings, carried, 1));
    }

    /** {@code id} 那条合成配方;没有、或它不是在合成格里做的,当场失败。 */
    private static RecipeHolder<CraftingRecipe> named(Identifier id, ServerLevel level) {
        RecipeHolder<?> found = level.recipeAccess().byKey(ResourceKey.create(Registries.RECIPE, id)).orElse(null);
        if (found != null && !RecipeBook.isCrafting(found.value())) {
            throw new ApiError(ErrorKind.FAILED, "recipe " + id + " is not made in a crafting grid: its category is "
                    + RecipeBook.categoryOf(found.value()),
                    "minecraft.recipes(item) shows how it is made and at which station");
        }
        if (found == null || !(found.value() instanceof CraftingRecipe recipe) || recipe.isSpecial()
                || ingredientsOf(recipe).isEmpty()) {
            throw new ApiError(ErrorKind.NOT_FOUND, "no crafting recipe " + id,
                    "minecraft.recipes(item) lists every recipe that makes an item, each with its id");
        }
        @SuppressWarnings("unchecked")
        RecipeHolder<CraftingRecipe> holder = (RecipeHolder<CraftingRecipe>) found;
        return holder;
    }

    /** 照这个摆法合得出一份;合不出按缺料失败,数据里是缺的那几样。 */
    private static void enough(NumenPlayer self, List<Ingredient> ings, String name, List<Stacks.Kind> carried,
                               CraftPlan plan) {
        if (plan.times() == 0) {
            List<String> missing = missingFor(self, ings, carried, plan);
            throw new ApiError(ErrorKind.NO_MATERIAL, shortOf(name, missing), null, Map.of("missing", missing));
        }
    }

    /** 料不够合 {@code what}、缺哪几样的那句话。 */
    private static String shortOf(String what, List<String> missing) {
        return "not enough materials for " + what + " — missing: " + String.join(", ", missing);
    }

    /** {@code minecraft.craftable}:她背着的料现在合得出的每一条合成配方。 */
    public static List<Recipe> craftable(NumenPlayer self) {
        ServerLevel level = self.level();
        List<Stacks.Kind> carried = carried(self);
        List<Recipe> recipes = new ArrayList<>();
        // 服务端没有按类型取配方的公开口:全表走一遍,只看合成格里做的
        for (RecipeHolder<?> holder : level.recipeAccess().getRecipes()) {
            if (!RecipeBook.isCrafting(holder.value())) {
                continue;
            }
            try {
                CraftingRecipe recipe = (CraftingRecipe) holder.value();
                ItemStack result = RecipeProbe.resultOf(recipe, level.registryAccess());
                if (recipe.isSpecial() || result.isEmpty() || !RecipeProbe.usableIngredients(recipe)
                        || ingredientsOf(recipe).isEmpty() || gridOf(recipe) == 0
                        || CraftPlan.of(ingredientsOf(recipe), carried, 1).times() == 0) {
                    continue;
                }
                recipes.add(recipe(holder, recipe, result, self));
            } catch (RuntimeException broken) {
                // 坏一条丢一条,记下 id 方便去上游反馈;绝不让它杀掉整个调用
                com.dwinovo.numen.plugins.minecraft.Constants.LOG.debug(
                        "[numen-craft] recipe {} is broken, skipped: {}", holder.id(), broken.toString());
            }
        }
        return recipes;
    }

    /**
     * 一条合成配方:编号、合出几件、每格的料、装得下的最小的格,以及照她背着的合一次还缺什么(不缺时没有)。
     * {@code minecraft.recipes} 与 {@code minecraft.craftable} 共用这一份。
     */
    static Recipe recipe(RecipeHolder<?> holder, CraftingRecipe recipe, ItemStack result, NumenPlayer self) {
        List<Ingredient> ings = ingredientsOf(recipe);
        List<Stacks.Kind> carried = carried(self);
        CraftPlan plan = CraftPlan.of(ings, carried, 1);
        return new Recipe(Optional.of(holder.id().identifier().toString()), RecipeBook.categoryOf(recipe),
                Optional.empty(), BuiltInRegistries.ITEM.getKey(result.getItem()).toString(), result.getCount(),
                List.of(), ings.stream().map(ing -> RecipeBook.describeIngredient(self, ing)).toList(), List.of(),
                Optional.of(gridOf(recipe)),
                plan.times() == 0 ? Optional.of(missingFor(self, ings, carried, plan))
                        : Optional.empty(), Optional.empty());
    }

    /** {@code w}×{@code h} 的格装不下这条配方时说要去工作台合的那句话;装得下是 {@code null}。 */
    static String gridTooSmall(CraftingRecipe recipe, String name, int w, int h) {
        if (fits(recipe, w, h)) {
            return null;
        }
        return name + " needs a " + gridOf(recipe) + "x" + gridOf(recipe) + " grid; this one is " + w + "x" + h
                + " — craft it at a crafting table: minecraft.craft(id, {at = cell}) (minecraft.make finds one)";
    }

    /** 这条合成配方装得下的最小的格:2(她自己的)、3(工作台);更大的(模组工位)是 0。 */
    static int gridOf(CraftingRecipe recipe) {
        return fits(recipe, 2, 2) ? 2 : fits(recipe, 3, 3) ? 3 : 0;
    }

    /**
     * 把摆好的 {@code times} 份一份一份拿走。每拿走一份料就变了、结果格重算,出哪条配方由谁说了算又是一次新的问题,所以每一份都先让格子
     * 出 {@code recipe}({@link GridRecipe#settle}),出的是它才拿。
     *
     * @return 没拿完是为什么;拿完了是 {@code null}
     */
    private static String takeAll(AbstractContainerMenu menu, NumenPlayer self, Grid grid,
                                  RecipeHolder<CraftingRecipe> recipe, ItemStack wanted, int times) {
        Slot out = menu.slots.get(grid.result());
        self.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, false);
        for (int i = 0; i < times; i++) {
            if (!GridRecipe.settle(self, menu, recipe, () -> makes(out, wanted, self.level()))) {
                return "the grid makes " + (out.hasItem() ? StackLabel.of(self, out.getItem()) : "nothing")
                        + " from these materials, another mod or a server rule decides that";
            }
            // 整份放得下才拿:放不下的那几件原版会丢在地上
            if (PlayerInv.room(menu, self.getInventory(), out.getItem()) < out.getItem().getCount()) {
                return "your inventory has no room for more of it";
            }
            // 从结果格拿走一份,就是 shift 点它时原版做的那一步:成品进背包,每格扣一份料,还回空桶这类
            menu.quickMoveStack(self, grid.result());
        }
        return null;
    }

    /**
     * 结果格里现在出的是不是 {@code wanted}。光认物品分不出同一种物品、个数或带的东西不同的两条配方,所以结果格记着照哪条配方算的,
     * 就比那条配方的产物;不记的(有的模组合成台)只认物品。
     */
    private static boolean makes(Slot out, ItemStack wanted, ServerLevel level) {
        if (!out.getItem().is(wanted.getItem())) {
            return false;
        }
        RecipeHolder<?> used = out.container instanceof RecipeCraftingHolder holder ? holder.getRecipeUsed() : null;
        return used == null
                || ItemStack.matches(RecipeProbe.resultOf(used.value(), level.registryAccess()), wanted);
    }

    /**
     * 原版让格子出这条配方的办法({@link com.dwinovo.numen.api.Questions#GRID_RECIPE}):把它当优先配方重算结果格。直接要这趟计算,
     * 不等 {@code slotsChanged}——那是个可被覆写的触发器,把重算推迟到之后 server tick 的模组覆写的正是它,这一刻读到的结果格还是
     * 空的(#110)。容器从界面自己的槽位上取({@code Slot.container}),所以工作台和她自己的 2×2 走同一条;不是原版那两种容器的
     * (模组自定义合成台),原版没有办法。
     */
    public static Runnable vanillaWay(ServerPlayer body, AbstractContainerMenu menu, RecipeHolder<CraftingRecipe> recipe) {
        Grid grid = findGrid(menu);
        if (grid != null && menu.slots.get(grid.cells()[0]).container instanceof CraftingContainer cells
                && menu.slots.get(grid.result()).container instanceof ResultContainer result) {
            return () -> NumenServices.VANILLA.recomputeCraftingResult(menu, body.level(), body, cells, result, recipe);
        }
        return null;
    }

    // ---- recipe feasibility ----

    /** The recipe's non-empty ingredients — the per-craft shopping list. */
    private static List<Ingredient> ingredientsOf(CraftingRecipe recipe) {
        return recipe.placementInfo().ingredients().stream().filter(i -> !i.isEmpty()).toList();
    }

    private static boolean fits(CraftingRecipe recipe, int w, int h) {
        if (recipe instanceof ShapedRecipe s) {
            return s.getWidth() <= w && s.getHeight() <= h;
        }
        return ingredientsOf(recipe).size() <= w * h;
    }

    /** 配方的每样料({@link #ingredientsOf} 的次序)放在宽 {@code gridW} 的格里的第几格;有形的靠左上角。 */
    private static List<Integer> cellsOf(CraftingRecipe recipe, int gridW) {
        List<Integer> cells = new ArrayList<>();
        if (recipe instanceof ShapedRecipe s) {
            var shape = s.getIngredients();   // 空格是 Optional.empty()
            for (int i = 0; i < shape.size(); i++) {
                if (shape.get(i).map(ing -> !ing.isEmpty()).orElse(false)) {
                    cells.add(i / s.getWidth() * gridW + i % s.getWidth());
                }
            }
        } else {
            for (int i = 0; i < ingredientsOf(recipe).size(); i++) {
                cells.add(i);
            }
        }
        return cells;
    }

    /**
     * 合一份还缺的,一样一行:{@code 2x minecraft:iron_ingot (need 3, have 1)}。have 是摆法分给这样料的格数。她还带着同一种物品、
     * 这条配方却不收的(没有要的附魔这类),一并说有几件。
     */
    static List<String> missingFor(NumenPlayer self, List<Ingredient> ings, List<Stacks.Kind> carried, CraftPlan plan) {
        Map<String, List<Integer>> cells = new LinkedHashMap<>();
        for (int i = 0; i < ings.size(); i++) {
            cells.computeIfAbsent(RecipeBook.describeIngredient(self, ings.get(i)), k -> new ArrayList<>()).add(i);
        }
        List<String> out = new ArrayList<>();
        cells.forEach((what, at) -> {
            long have = at.stream().filter(i -> plan.kinds().get(i) != null).count();
            if (have == at.size()) {
                return;
            }
            Ingredient ing = ings.get(at.get(0));
            int refused = carried.stream().filter(kind -> !ing.test(kind.sample())
                    && ing.items().anyMatch(taken -> taken.value() == kind.sample().getItem()))
                    .mapToInt(Stacks.Kind::count).sum();
            out.add(at.size() - have + "x " + what + " (need " + at.size() + ", have " + have
                    + (refused == 0 ? "" : "; " + refused + " you carry are not the kind this recipe takes") + ")");
        });
        return out;
    }

    // ---- menu plumbing ----

    /** Detect a crafting surface generically: CraftingContainer-backed slots + the ResultSlot. */
    private static Grid findGrid(AbstractContainerMenu menu) {
        if (menu == null) {
            return null;
        }
        int w = 0, h = 0, result = -1;
        int[] cells = null;
        for (Slot slot : menu.slots) {
            if (slot instanceof ResultSlot) {
                result = slot.index;
                continue;
            }
            if (slot.container instanceof CraftingContainer cc) {
                if (cells == null) {
                    w = cc.getWidth();
                    h = cc.getHeight();
                    cells = new int[w * h];
                    Arrays.fill(cells, -1);
                }
                int pos = slot.getContainerSlot();
                if (pos >= 0 && pos < cells.length) {
                    cells[pos] = slot.index;
                }
            }
        }
        return (cells == null || result < 0) ? null : new Grid(w, h, cells, result);
    }

    /** 她带着能拿来合的料,每种一项。 */
    private static List<Stacks.Kind> carried(NumenPlayer self) {
        return Stacks.kinds(contents(bagSlots(self.inventoryMenu, self)));
    }

    /**
     * The slots of {@code menu} her materials come from: main inventory + hotbar (container slots 0–35) — armor and
     * offhand stay on — and only those she may take from.
     */
    private static List<Slot> bagSlots(AbstractContainerMenu menu, NumenPlayer self) {
        return menu.slots.stream().filter(slot -> slot.container == self.getInventory() && slot.getContainerSlot() < 36
                && slot.mayPickup(self)).toList();
    }

    private static List<Slot> cellSlots(AbstractContainerMenu menu, Grid grid) {
        return Arrays.stream(grid.cells()).filter(idx -> idx >= 0).mapToObj(menu.slots::get).toList();
    }

    private static List<ItemStack> contents(List<Slot> slots) {
        return slots.stream().map(Slot::getItem).filter(stack -> !stack.isEmpty()).toList();
    }

    /** {@code a} 里比 {@code b} 多出来的,每种一项。 */
    private static List<Stacks.Kind> less(List<Stacks.Kind> a, List<Stacks.Kind> b) {
        List<Stacks.Kind> more = new ArrayList<>();
        for (Stacks.Kind kind : a) {
            int left = kind.count() - b.stream().filter(other -> Stacks.sameKind(other.sample(), kind.sample()))
                    .mapToInt(Stacks.Kind::count).sum();
            if (left > 0) {
                more.add(new Stacks.Kind(kind.sample(), left));
            }
        }
        return more;
    }

    /** 每种一行:{@code 3x minecraft:oak_planks}。 */
    private static List<String> lines(NumenPlayer self, List<Stacks.Kind> kinds) {
        return kinds.stream().map(kind -> kind.count() + "x " + StackLabel.of(self, kind.sample())).toList();
    }

    /** 照摆法把每一格一次放足,从背包格里直接拿;有一格没收下该收的件数是 false(没收下的已放回背包)。 */
    private static boolean lay(AbstractContainerMenu menu, NumenPlayer self, Grid grid, List<Integer> cells,
                               CraftPlan plan) {
        for (int i = 0; i < cells.size(); i++) {
            int idx = grid.cells()[cells.get(i)];
            if (idx < 0) {
                return false;
            }
            ItemStack left = menu.slots.get(idx).safeInsert(take(menu, self, plan.kinds().get(i), plan.times()));
            if (!left.isEmpty()) {
                self.getInventory().placeItemBackInInventory(left, Prediction.SERVER_ONLY);
                return false;
            }
        }
        return true;
    }

    /** 从背包格里拿 {@code n} 件 {@code kind}。 */
    private static ItemStack take(AbstractContainerMenu menu, NumenPlayer self, ItemStack kind, int n) {
        int got = 0;
        for (Slot slot : bagSlots(menu, self)) {
            if (got < n && Stacks.sameKind(slot.getItem(), kind)) {
                got += slot.safeTake(n - got, Integer.MAX_VALUE, self).getCount();
            }
        }
        return kind.copyWithCount(got);
    }

    /** 把格里剩的收回背包,格子空着留下;背包放不下的照原版关界面时那样掉在脚边,交回掉的那些,每种一项。 */
    private static List<Stacks.Kind> putBack(AbstractContainerMenu menu, NumenPlayer self, Grid grid) {
        List<ItemStack> dropped = new ArrayList<>();
        for (Slot cell : cellSlots(menu, grid)) {
            if (cell.hasItem()) {
                menu.clicked(cell.index, 0, ContainerInput.QUICK_MOVE, self);
            }
            if (cell.hasItem()) {
                ItemStack left = cell.remove(cell.getItem().getCount());
                dropped.add(left.copy());
                self.drop(left, false, Prediction.SERVER_ONLY);
            }
        }
        return Stacks.kinds(dropped);
    }
}
