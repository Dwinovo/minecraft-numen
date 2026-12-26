package com.dwinovo.numen.plugins.minecraft.tools;

import com.dwinovo.numen.api.entity.Stacks;
import com.dwinovo.numen.script.ApiError;
import com.dwinovo.numen.script.ErrorKind;
import com.dwinovo.numen.plugins.minecraft.PlayerInv;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.sdk.Doc;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.inventory.ResultContainer;
import net.minecraft.world.inventory.ResultSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import com.dwinovo.numen.api.knowledge.Recipe;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.ShapedRecipe;

import com.dwinovo.numen.plugins.minecraft.platform.NumenServices;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * The {@code inv craft} command: one craft in a crafting grid — lay one batch of a named recipe
 * (up to a stack per cell) into the REAL grid via menu clicks and shift-take the result once. Everything runs
 * through the vanilla container path ({@code menu.clicked} on a live {@code CraftingMenu} / {@code InventoryMenu}),
 * so recipe-unlock, stats, ingredient remainders (bucket back from milk) and container-observing mods all see a
 * normal player crafting — items never appear out of thin air.
 *
 * <p>The grid is the one of the menu the caller hands in: her own 2x2 ({@code inventoryMenu}), or the one a crafting
 * table opened inside the job that walks to it and closes it again ({@code minecraft.craft} with {@code at}).
 * Which recipe to use and finding a crafting table are the Lua module {@code minecraft.make}'s; the recipe facts it
 * decides with (the smallest grid a recipe fits, what she is short of) are read here, the same as the craft checks
 * them.
 */
public final class CraftOps {

    /** One call crafts at most this many times per cell: a full stack. */
    private static final int MAX_BATCH = 64;

    /** One grid cell to fill: row-major position in the target grid + what goes there. */
    private record Placement(int gridPos, Ingredient ing) {}

    /** The clickable geometry of an open crafting surface. */
    private record Grid(int w, int h, int[] cells, int result) {}

    /** 合了一次:合出几件、现在背着几件、用掉什么、还回来什么(牛奶桶还回空桶这类),背着的料够不够再合。 */
    @Doc("What one craft made.")
    public record Crafted(@Doc("How many it made.") int crafted,
                          @Doc("How many you carry now.") int carrying,
                          @Doc("What it used, 3x oak_planks.") List<String> used,
                          @Doc("What came back, a bucket from milk.") List<String> gotBack,
                          @Doc("Whether what you carry crafts more of it: call again for the rest.") boolean more) {}

    /**
     * {@code minecraft.craft}:在 {@code menu} 的合成格里照 {@code id} 那条配方合一次,至多合到 {@code want} 件。
     *
     * @param menu 合成格在哪个界面里:她自己的背包界面(2x2),或这件活右键工作台打开的那个
     */
    public static Crafted craft(ResourceLocation id, int want, NumenPlayer self, AbstractContainerMenu menu) {
        ServerLevel level = self.serverLevel();
        CraftingRecipe recipe = named(id, level);
        ItemStack result = RecipeProbe.resultOf(recipe, level.registryAccess());
        Item target = result.getItem();
        String name = BuiltInRegistries.ITEM.getKey(target).getPath();

        Grid grid = findGrid(menu);
        if (grid == null) {
            throw new ApiError(ErrorKind.FAILED, "it has no crafting grid to craft " + name + " in: craft at a "
                    + "crafting table", null);
        }
        // 先把搁在格子里的收回来,再数料
        sweepGrid(menu, self, grid);
        List<Ingredient> ings = ingredientsOf(recipe);
        enough(ings, name, poolOf(menu, self));
        String tooSmall = gridTooSmall(recipe, name, grid.w(), grid.h());
        if (tooSmall != null) {
            throw new ApiError(ErrorKind.FAILED, tooSmall, null);
        }
        if (!settleCarried(menu, self)) {
            throw new ApiError(ErrorKind.FAILED, "the cursor is holding items and no inventory slot is free to put "
                    + "them down — free a slot first (minecraft.drop).", null);
        }

        List<Stacks.Kind> beforeKinds = poolOf(menu, self);
        Map<Item, Long> before = itemTotals(beforeKinds);
        int output = Math.max(1, result.getCount());
        long safeWant = Math.max(1L, want);
        int wantBatch = (int) Math.min(((safeWant - 1L) / output) + 1L, MAX_BATCH);
        int batch = feasibleBatch(ings, beforeKinds, wantBatch);
        ItemStack[] plan = batch > 0 ? matchBatch(ings, beforeKinds, batch) : null;
        if (plan == null) {
            throw new ApiError(ErrorKind.FAILED, "couldn't plan a batch for " + name + ".", null);
        }
        List<Placement> pls = placements(recipe, grid.w());
        // Lay out the planned batch: each cell receives the exact matching stack kind chosen by matchBatch.
        for (int i = 0; i < pls.size(); i++) {
            Placement pl = pls.get(i);
            ItemStack pick = plan[i];
            int pos = pl.gridPos();
            int cellIdx = pick == null || pos < 0 || pos >= grid.cells().length ? -1 : grid.cells()[pos];
            if (cellIdx < 0 || placeIntoCell(menu, self, cellIdx, pick, pl.ing(), batch) < batch) {
                sweepGrid(menu, self, grid);
                throw new ApiError(ErrorKind.FAILED, "couldn't lay " + name + " out in the grid: a cell took fewer "
                        + "items than the recipe needs", null);
            }
        }
        // 摆完就自己要一次重算,不等 slotsChanged。那是个可被覆写的触发器:把重算推迟到
        // 之后 server tick 的模组覆写的正是它,于是这一刻读到的结果槽还是空的(#110)。
        // 结果槽只有原版那一趟写,这里直接要它算,对原版和那类模组都成立。
        recompute(menu, grid, self);
        if (menu.slots.get(grid.result()).getItem().isEmpty()) {
            sweepGrid(menu, self, grid);
            throw new ApiError(ErrorKind.FAILED, "the laid-out grid doesn't form " + name + " (another mod overrides "
                    + "this grid?)", null);
        }
        int have0 = PlayerInv.count(self.getInventory(), target);
        menu.clicked(grid.result(), 0, ClickType.QUICK_MOVE, self);   // vanilla mass-craft + onTake
        self.swing(InteractionHand.MAIN_HAND);
        sweepGrid(menu, self, grid);
        int crafted = PlayerInv.count(self.getInventory(), target) - have0;
        if (crafted <= 0) {
            throw new ApiError(ErrorKind.FAILED, "crafted nothing — your inventory is full and the result doesn't "
                    + "fit.", null);
        }

        // Report material flow as inventory deltas (covers remainders like buckets coming back).
        List<Stacks.Kind> afterKinds = poolOf(menu, self);
        Map<Item, Long> after = itemTotals(afterKinds);
        List<String> used = new ArrayList<>();
        List<String> back = new ArrayList<>();
        for (Item item : union(before, after)) {
            long delta = after.getOrDefault(item, 0L) - before.getOrDefault(item, 0L);
            String path = BuiltInRegistries.ITEM.getKey(item).getPath();
            if (delta < 0) {
                used.add((-delta) + "x " + path);
            } else if (delta > 0 && item != target) {
                back.add(delta + "x " + path);
            }
        }
        return new Crafted(crafted, PlayerInv.carriedCount(self.getInventory(), target), used, back,
                feasibleBatch(ings, afterKinds, 1) > 0);
    }

    /**
     * 走到工作台之前就判得了的:有没有这条合成配方、她背着的料够不够合一次。不够当场按缺料失败,数据里是缺的那几样;不碰任何格子。
     */
    public static void ready(ResourceLocation id, NumenPlayer self) {
        ServerLevel level = self.serverLevel();
        CraftingRecipe recipe = named(id, level);
        enough(ingredientsOf(recipe), BuiltInRegistries.ITEM.getKey(RecipeProbe.resultOf(recipe, level.registryAccess())
                .getItem()).getPath(), poolOf(self.inventoryMenu, self));
    }

    /** {@code id} 那条合成配方;没有、或它不是在合成格里做的,当场失败。 */
    private static CraftingRecipe named(ResourceLocation id, ServerLevel level) {
        net.minecraft.world.item.crafting.Recipe<?> found = level.getRecipeManager().byKey(id).orElse(null);
        if (found != null && !RecipeBook.isCrafting(found)) {
            throw new ApiError(ErrorKind.FAILED, "recipe " + id + " is not made in a crafting grid: its category is "
                    + RecipeBook.categoryOf(found),
                    "minecraft.recipes(item) shows how it is made and at which station");
        }
        if (found == null || !(found instanceof CraftingRecipe recipe) || recipe.isSpecial()
                || ingredientsOf(recipe).isEmpty()) {
            throw new ApiError(ErrorKind.NOT_FOUND, "no crafting recipe " + id,
                    "minecraft.recipes(item) lists every recipe that makes an item, each with its id");
        }
        return recipe;
    }

    /** {@code pool} 里的料够照这几样合一次;不够按缺料失败,数据里是缺的那几样。 */
    private static void enough(List<Ingredient> ings, String name, List<Stacks.Kind> pool) {
        if (feasibleBatch(ings, pool, 1) == 0) {
            List<String> missing = missingFor(ings, pool);
            String shortfall = missing.isEmpty() ? "no combination of your items fills all the cells"
                    : "missing: " + String.join(", ", missing);
            throw new ApiError(ErrorKind.NO_MATERIAL, "not enough materials for " + name + " — " + shortfall
                    + ".", null, Map.of("missing", missing));
        }
    }

    /** {@code minecraft.craftable}:她背着的料现在合得出的每一条合成配方。 */
    public static List<Recipe> craftable(NumenPlayer self) {
        ServerLevel level = self.serverLevel();
        List<Stacks.Kind> pool = poolOf(self.inventoryMenu, self);
        List<Recipe> recipes = new ArrayList<>();
        for (CraftingRecipe recipe : level.getRecipeManager().getAllRecipesFor(RecipeType.CRAFTING)) {
            try {
                ItemStack result = RecipeProbe.resultOf(recipe, level.registryAccess());
                if (recipe.isSpecial() || result.isEmpty() || !RecipeProbe.usableIngredients(recipe)
                        || ingredientsOf(recipe).isEmpty() || gridOf(recipe) == 0
                        || feasibleBatch(ingredientsOf(recipe), pool, 1) == 0) {
                    continue;
                }
                recipes.add(recipe(recipe, result, self));
            } catch (RuntimeException broken) {
                // 坏一条丢一条,记下 id 方便去上游反馈;绝不让它杀掉整个调用
                com.dwinovo.numen.plugins.minecraft.Constants.LOG.debug(
                        "[numen-craft] recipe {} is broken, skipped: {}", recipe.getId(), broken.toString());
            }
        }
        return recipes;
    }

    /**
     * 一条合成配方:编号、合出几件、每格的料、装得下的最小的格,以及照她背着的合一次还缺什么(不缺时没有)。
     * {@code minecraft.recipes} 与 {@code minecraft.craftable} 共用这一份。
     */
    static Recipe recipe(CraftingRecipe recipe, ItemStack result, NumenPlayer self) {
        List<Ingredient> ings = ingredientsOf(recipe);
        List<Stacks.Kind> pool = poolOf(self.inventoryMenu, self);
        return new Recipe(java.util.Optional.of(recipe.getId().toString()), RecipeBook.categoryOf(recipe),
                java.util.Optional.empty(), BuiltInRegistries.ITEM.getKey(result.getItem()).toString(), result.getCount(),
                List.of(), ings.stream().map(RecipeBook::describeIngredient).toList(), List.of(),
                java.util.Optional.of(gridOf(recipe)),
                feasibleBatch(ings, pool, 1) == 0 ? java.util.Optional.of(missingFor(ings, pool))
                        : java.util.Optional.empty(), java.util.Optional.empty());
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
     * 按当前格局重算结果槽。容器从菜单自己的槽位上取({@code Slot.container}),所以
     * 工作台和她自己的 2×2 走同一条;拿不到原版那两种容器的(模组自定义合成台)就不动。
     */
    private static void recompute(AbstractContainerMenu menu, Grid grid, NumenPlayer self) {
        if (!(self.level() instanceof ServerLevel level)) {
            return;
        }
        Container cells = menu.slots.get(grid.cells()[0]).container;
        Container out = menu.slots.get(grid.result()).container;
        if (cells instanceof CraftingContainer craft && out instanceof ResultContainer result) {
            NumenServices.VANILLA.recomputeCraftingResult(menu, level, self, craft, result);
        }
    }

    private static TreeSet<Item> union(Map<Item, Long> a, Map<Item, Long> b) {
        TreeSet<Item> keys = new TreeSet<>((x, y) -> BuiltInRegistries.ITEM.getKey(x).compareTo(
                BuiltInRegistries.ITEM.getKey(y)));
        keys.addAll(a.keySet());
        keys.addAll(b.keySet());
        return keys;
    }

    // ---- recipe feasibility ----

    /** The recipe's non-empty ingredients — the per-craft shopping list. */
    private static List<Ingredient> ingredientsOf(CraftingRecipe recipe) {
        return recipe.getIngredients().stream().filter(i -> !i.isEmpty()).toList();
    }

    private static boolean fits(CraftingRecipe recipe, int w, int h) {
        if (recipe instanceof ShapedRecipe s) {
            return s.getWidth() <= w && s.getHeight() <= h;
        }
        return ingredientsOf(recipe).size() <= w * h;
    }

    /** Where each ingredient goes in a grid of width {@code gridW} (shaped anchors top-left). */
    private static List<Placement> placements(CraftingRecipe recipe, int gridW) {
        List<Placement> out = new ArrayList<>();
        if (recipe instanceof ShapedRecipe s) {
            int w = s.getWidth(), h = s.getHeight();
            var cells = s.getIngredients();
            for (int r = 0; r < h; r++) {
                for (int c = 0; c < w; c++) {
                    Ingredient ing = cells.get(r * w + c);
                    if (!ing.isEmpty()) {
                        out.add(new Placement(r * gridW + c, ing));
                    }
                }
            }
        } else {
            int pos = 0;
            for (Ingredient ing : recipe.getIngredients()) {
                if (!ing.isEmpty()) {
                    out.add(new Placement(pos++, ing));
                }
            }
        }
        return out;
    }

    /**
     * The largest per-cell stack size {@code <= wantBatch} the pool can feed for one grid
     * layout (exact capacitated bipartite matching across shared stack kinds). 0 = can't craft once.
     */
    static int feasibleBatch(List<Ingredient> ings, List<Stacks.Kind> pool, int wantBatch) {
        if (ings.isEmpty() || wantBatch <= 0 || pool.isEmpty()) {
            return 0;
        }
        long total = 0;
        for (Stacks.Kind kind : pool) {
            total += kind.count();
        }
        int hi = (int) Math.min(wantBatch, total / ings.size());
        int lo = 0;
        while (lo < hi) {
            int mid = (lo + hi + 1) >>> 1;
            if (matchBatch(ings, pool, mid) != null) {
                lo = mid;
            } else {
                hi = mid - 1;
            }
        }
        return lo;
    }

    /**
     * Assign every ingredient cell to a matching stack kind for batch size {@code n}, respecting
     * {@code ing.test(sample)}, {@code n <= maxStackSize}, and shared pool capacity {@code count / n}.
     */
    private static ItemStack[] matchBatch(List<Ingredient> ings, List<Stacks.Kind> pool, int n) {
        int m = ings.size();
        if (m == 0 || n <= 0) {
            return null;
        }
        List<Stacks.Kind> kinds = new ArrayList<>(pool);
        kinds.sort((a, b) -> Integer.compare(b.count(), a.count()));
        int kCount = kinds.size();
        int[] cap = new int[kCount];
        int totalCap = 0;
        for (int k = 0; k < kCount; k++) {
            Stacks.Kind kind = kinds.get(k);
            int maxStack = kind.sample().getMaxStackSize();
            cap[k] = maxStack >= n ? Math.min(m, kind.count() / n) : 0;
            totalCap += cap[k];
        }
        if (totalCap < m) {
            return null;
        }
        boolean[][] compat = new boolean[m][kCount];
        for (int i = 0; i < m; i++) {
            Ingredient ing = ings.get(i);
            boolean any = false;
            for (int k = 0; k < kCount; k++) {
                if (cap[k] > 0 && ing.test(kinds.get(k).sample())) {
                    compat[i][k] = true;
                    any = true;
                }
            }
            if (!any) {
                return null;
            }
        }
        @SuppressWarnings("unchecked")
        List<Integer>[] assigned = new List[kCount];
        for (int k = 0; k < kCount; k++) {
            assigned[k] = new ArrayList<>(cap[k]);
        }
        int[] cellToKind = new int[m];
        Arrays.fill(cellToKind, -1);
        for (int i = 0; i < m; i++) {
            boolean[] visited = new boolean[kCount];
            if (!augment(i, compat, cap, assigned, cellToKind, visited)) {
                return null;
            }
        }
        ItemStack[] picks = new ItemStack[m];
        for (int i = 0; i < m; i++) {
            picks[i] = kinds.get(cellToKind[i]).sample();
        }
        return picks;
    }

    private static boolean augment(int cell, boolean[][] compat, int[] cap, List<Integer>[] assigned,
                                   int[] cellToKind, boolean[] visited) {
        for (int k = 0; k < cap.length; k++) {
            if (!compat[cell][k] || visited[k]) {
                continue;
            }
            visited[k] = true;
            if (assigned[k].size() < cap[k]) {
                assigned[k].add(cell);
                cellToKind[cell] = k;
                return true;
            }
            for (int idx = 0; idx < assigned[k].size(); idx++) {
                int other = assigned[k].get(idx);
                if (augment(other, compat, cap, assigned, cellToKind, visited)) {
                    assigned[k].set(idx, cell);
                    cellToKind[cell] = k;
                    return true;
                }
            }
        }
        return false;
    }

    /** "3x iron_ingot (have 1)" lines for every ingredient the pool can't cover once. */
    static List<String> missingFor(List<Ingredient> ings, List<Stacks.Kind> pool) {
        Map<String, int[]> tally = new LinkedHashMap<>();       // desc -> [need]
        Map<String, Ingredient> rep = new LinkedHashMap<>();
        for (Ingredient ing : ings) {
            String desc = RecipeBook.describeIngredient(ing);
            tally.computeIfAbsent(desc, k -> new int[1])[0]++;
            rep.putIfAbsent(desc, ing);
        }
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, int[]> e : tally.entrySet()) {
            int need = e.getValue()[0];
            Ingredient ing = rep.get(e.getKey());
            long have = 0;
            for (Stacks.Kind kind : pool) {
                if (ing.test(kind.sample())) {
                    have += kind.count();
                }
            }
            if (have < need) {
                out.add(need + "x " + e.getKey() + " (have " + have + ")");
            }
        }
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

    /**
     * The body's spendable materials as seen through {@code menu}: player-side slots only,
     * and only main inventory + hotbar (container slots 0–35) — armor and offhand stay on.
     * Grouped by exact item + NBT so ingredient checks preserve component semantics.
     */
    private static List<Stacks.Kind> poolOf(AbstractContainerMenu menu, NumenPlayer self) {
        if (menu == null) {
            return List.of();
        }
        List<ItemStack> stacks = new ArrayList<>();
        for (Slot slot : menu.slots) {
            if (slot.container != self.getInventory()) {
                continue;
            }
            int containerSlot = slot.getContainerSlot();
            if (containerSlot < 0 || containerSlot >= PlayerInv.BUILDABLE_SLOTS) {
                continue;
            }
            ItemStack s = slot.getItem();
            if (!s.isEmpty()) {
                stacks.add(s);
            }
        }
        return Stacks.kinds(stacks);
    }

    private static Map<Item, Long> itemTotals(List<Stacks.Kind> pool) {
        Map<Item, Long> totals = new HashMap<>();
        for (Stacks.Kind kind : pool) {
            totals.merge(kind.sample().getItem(), (long) kind.count(), Long::sum);
        }
        return totals;
    }

    /** Put {@code n} of the stack kind matching {@code sample} into one grid cell via clicks; returns how many landed. */
    private static int placeIntoCell(AbstractContainerMenu menu, NumenPlayer self, int cellIdx,
                                     ItemStack sample, Ingredient ing, int n) {
        int placed = 0;
        int guard = 0;
        while (placed < n && guard++ < 40) {
            int src = -1;
            for (Slot slot : menu.slots) {
                if (slot.container != self.getInventory()) {
                    continue;
                }
                int containerSlot = slot.getContainerSlot();
                if (containerSlot < 0 || containerSlot >= PlayerInv.BUILDABLE_SLOTS) {
                    continue;
                }
                ItemStack s = slot.getItem();
                if (!s.isEmpty() && Stacks.sameKind(sample, s) && ing.test(s)) {
                    src = slot.index;
                    break;
                }
            }
            if (src < 0) {
                break;
            }
            int before = placed;
            MenuOps.dripInto(menu, self, src, cellIdx, n - placed);
            placed = menu.slots.get(cellIdx).getItem().getCount();
            if (placed <= before) {
                break;   // 这一轮没放进任何东西(抓空/拒收),别空转
            }
        }
        return placed;
    }

    /** Shift every non-empty grid cell back into the inventory. */
    private static void sweepGrid(AbstractContainerMenu menu, NumenPlayer self, Grid grid) {
        if (menu == null || grid == null) {
            return;
        }
        for (int idx : grid.cells()) {
            if (idx >= 0 && idx < menu.slots.size() && !menu.slots.get(idx).getItem().isEmpty()) {
                menu.clicked(idx, 0, ClickType.QUICK_MOVE, self);
            }
        }
    }

    /** Park a carried stack into a free main-inventory slot; false if none accepts it. */
    private static boolean settleCarried(AbstractContainerMenu menu, NumenPlayer self) {
        if (menu.getCarried().isEmpty()) {
            return true;
        }
        for (Slot slot : menu.slots) {
            if (slot.container != self.getInventory() || slot.getContainerSlot() >= 36) {
                continue;
            }
            if (slot.getItem().isEmpty()) {
                menu.clicked(slot.index, 0, ClickType.PICKUP, self);
                return menu.getCarried().isEmpty();
            }
        }
        return false;
    }
}
