package com.dwinovo.numen.plugins.minecraft.home;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.entity.Stacks;
import com.dwinovo.numen.api.sdk.Doc;
import com.dwinovo.numen.api.sdk.Example;
import com.dwinovo.numen.api.sdk.Fn;
import com.dwinovo.numen.api.sdk.Omitted;
import com.dwinovo.numen.api.sdk.Pending;
import com.dwinovo.numen.api.sdk.ServerCall;
import com.dwinovo.numen.plugins.minecraft.home.OrderBook.*;
import com.dwinovo.numen.plugins.minecraft.pathing.api.Snapshots;
import com.dwinovo.numen.plugins.minecraft.pathing.plan.ToolChoice;
import com.dwinovo.numen.plugins.minecraft.task.station.StationTaskRecord.Deed;
import com.dwinovo.numen.plugins.minecraft.task.station.StationTaskRecord.Move;
import com.dwinovo.numen.plugins.minecraft.task.station.StationTaskRecord.Moved;
import com.dwinovo.numen.plugins.minecraft.tools.CraftOps;
import com.dwinovo.numen.plugins.minecraft.tools.RecipeProbe;
import com.dwinovo.numen.plugins.minecraft.tools.station.Stations;
import com.dwinovo.numen.script.ApiError;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.AbstractFurnaceMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.*;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.ChestType;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static com.dwinovo.numen.plugins.minecraft.home.OrderBook.failure;
import static com.dwinovo.numen.plugins.minecraft.home.OrderBook.invalid;

/** 交给工作台和容器任务执行，按实物重新盘点。工单只处理已知可按件计量的配方和普通物品。 */
public final class OrderApi {
    private OrderApi() {}

    public record Request(@Doc("Unique work order name.") String name, @Doc("Material id.") Item item,
                          @Doc("Total units including what is already carried. 1 to 256.") int count,
                          @Doc("Distinct single-output recipes made only of this material. Empty for cargo.") List<String> products,
                          @Doc("Dedicated single chest or barrel for the remainder.") BlockPos chest,
                          @Doc("Empty dedicated normal furnace.") @Omitted("no smelting") Optional<BlockPos> furnace,
                          @Doc("Existing crafting table.") @Omitted("no crafting") Optional<BlockPos> bench,
                          @Doc("Allow mining visible nearby diamond, iron, copper, gold or coal ores for this order.") @Omitted("false") Optional<Boolean> mine) {}
    public record Named(@Doc("Exact order name.") String name) {}
    public record Summary(String name, String item, int count, int cost, int surplus, List<String> products,
                          int made, int put, BlockPos chest, boolean started, boolean finished, boolean next) {}
    public record Review(Summary order, int carried, int stored, int initial, List<Integer> productCounts,
                         int emptySlots, int missing, int fuelEstimate, boolean verified) {}
    public record Phase(Review review, String action, String item, int amount, BlockPos at, int onHand) {}

    private static String dimension(NumenPlayer her) {
        return her.level().dimension().location().toString();
    }

    private static void ensureLoaded(NumenPlayer her, BlockPos pos) {
        if (!her.level().isInWorldBounds(pos) || !her.level().isLoaded(pos)) {
            throw new ApiError(com.dwinovo.numen.script.ErrorKind.NOT_FOUND,
                    "Order site is not loaded. Approach it before resuming.", null, Map.of("pos", pos));
        }
    }

    private static String id(Item item) { return BuiltInRegistries.ITEM.getKey(item).toString(); }

    private static Item item(String name) {
        var key = ResourceLocation.tryParse(name);
        if (key == null) throw invalid("Invalid item id.");
        return BuiltInRegistries.ITEM.getOptional(key).filter(i -> i != Items.AIR)
                .orElseThrow(() -> invalid("Unknown item: " + name));
    }

    private static int count(NumenPlayer her, Item item) {
        return Stacks.pick(her.getInventory(), Stacks.Which.exactly(new ItemStack(item))).map(Stacks.Pick::count).orElse(0);
    }

    private static int packSpace(ServerCall call) {
        return (int) call.her().getInventory().items.stream().filter(ItemStack::isEmpty).count();
    }

    private static Container box(NumenPlayer her, BlockPos pos, String expected) {
        ensureLoaded(her, pos);
        var state = her.level().getBlockState(pos);
        var be = her.level().getBlockEntity(pos);
        if (!expected.equals(BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString())
                || !(state.is(Blocks.BARREL) || state.is(Blocks.CHEST)
                && state.getValue(BlockStateProperties.CHEST_TYPE) == ChestType.SINGLE)
                || !(be instanceof Container c)) {
            throw failure("Use a loaded dedicated single chest or barrel. Check for changes.");
        }
        var data = be.saveWithoutMetadata();
        if (data.contains("LootTable") || !data.getString("Lock").isEmpty()) {
            throw failure("Use a loaded dedicated single chest or barrel. Check for changes.");
        }
        return c;
    }

    private static int contents(Container box, ItemStack sample) {
        int n = 0;
        for (int i = 0; i < box.getContainerSize(); i++) {
            ItemStack stack = box.getItem(i);
            if (Stacks.sameKind(stack, sample)) n += stack.getCount();
        }
        return n;
    }

    private static Id key(ServerCall call, String name) {
        return new Id(call.companion(), dimension(call.her()), name);
    }

    private static Summary summary(OrderBook book, Order o) {
        var p = o.plan;
        return new Summary(p.id().name(), p.item(), p.count(), p.cost(p.products().size()), p.surplus(),
                p.products().stream().map(Product::item).toList(), o.made(), o.put(), p.chest(), o.started(),
                o.finished(), book.first(o));
    }

    private static List<Ingredient> recipe(NumenPlayer her, Item output) {
        var key = BuiltInRegistries.ITEM.getKey(output);
        var r = her.serverLevel().getRecipeManager().byKey(key).orElse(null);
        if (!(r instanceof ShapedRecipe || r instanceof ShapelessRecipe) || r.isSpecial()
                || !RecipeProbe.usableIngredients(r)) throw invalid("Need a standard crafting recipe with id " + key);
        var result = RecipeProbe.resultOf(r, her.level().registryAccess());
        if (result.getCount() != 1 || !Stacks.sameKind(result, new ItemStack(output))) throw invalid("Unexpected recipe output.");
        var inputs = r.getIngredients().stream().filter(i -> !i.isEmpty()).toList();
        if (inputs.isEmpty() || inputs.size() > 9) throw invalid("Unsupported ingredient count.");
        return inputs;
    }

    private static int cost(NumenPlayer her, Item base, Item product) {
        List<Ingredient> inputs = recipe(her, product);
        for (var input : inputs) {
            if (!input.test(new ItemStack(base)) || java.util.Arrays.stream(input.getItems()).anyMatch(s -> !s.is(base))) {
                throw invalid("This recipe does not exclusively use " + id(base));
            }
        }
        return inputs.size();
    }

    private static void plainIngredients(NumenPlayer her, List<Ingredient> inputs) {
        for (var stack : her.getInventory().items) {
            if (!stack.isEmpty() && !Stacks.sameKind(stack, new ItemStack(stack.getItem()))
                    && inputs.stream().anyMatch(i -> i.test(stack))) {
                throw failure("Put away named or special ingredients before automatic crafting.");
            }
        }
    }

    private static final Map<Item, Item> RAW = Map.of(Items.IRON_INGOT, Items.RAW_IRON, Items.COPPER_INGOT, Items.RAW_COPPER,
            Items.GOLD_INGOT, Items.RAW_GOLD);

    private static AbstractFurnaceBlockEntity furnace(NumenPlayer her, BlockPos pos, Item base) {
        ensureLoaded(her, pos);
        Item raw = RAW.get(base);
        if (raw == null || !her.level().getBlockState(pos).is(Blocks.FURNACE)
                || !(her.level().getBlockEntity(pos) instanceof AbstractFurnaceBlockEntity f)) {
            throw failure("Use a dedicated normal furnace for iron, copper or gold.");
        }
        if (!f.saveWithoutMetadata().getString("Lock").isEmpty()) throw failure("Furnace is locked.");
        var recipe = her.serverLevel().getRecipeManager().getRecipeFor(RecipeType.SMELTING,
                new SimpleContainer(new ItemStack(raw)), her.level()).orElseThrow(() -> failure("Missing smelting recipe."));
        var output = RecipeProbe.resultOf(recipe, her.level().registryAccess());
        if (!Stacks.sameKind(output, new ItemStack(base)) || output.getCount() != 1 || recipe.getCookingTime() != 200) {
            throw failure("The smelting recipe changed. Review output and fuel manually.");
        }
        for (int i = 0; i < 3; i++) {
            var s = f.getItem(i);
            if (!s.isEmpty() && !Stacks.sameKind(s, new ItemStack(i == 0 ? raw : i == 1 ? Items.COAL : base))) {
                throw failure("Dedicated furnace contains other items.");
            }
        }
        return f;
    }

    @Fn("Queue a named production or cargo order. No blocks or items change. Review cost before running it.")
    @Example("minecraft.queue_order('gate','iron_ingot',32,{'iron_helmet','iron_chestplate','iron_leggings','iron_boots'},{x=5,y=65,z=4},{bench={x=3,y=65,z=6}})")
    public static Summary queueOrder(ServerCall call, Request args) {
        var her = call.her();
        if (args.products().size() > 16 || args.item() == Items.AIR) throw invalid("Invalid material or product count.");
        ensureLoaded(her, args.chest());
        String container = BuiltInRegistries.BLOCK.getKey(her.level().getBlockState(args.chest()).getBlock()).toString();
        box(her, args.chest(), container);
        var products = new ArrayList<Product>();
        for (String s : args.products()) {
            var product = item(s);
            products.add(new Product(id(product), cost(her, args.item(), product)));
        }
        if (!products.isEmpty() && args.bench().isEmpty()) throw invalid("Choose a crafting table.");
        args.bench().ifPresent(pos -> bench(her, pos));
        args.furnace().ifPresent(pos -> {
            if (!furnace(her, pos, args.item()).isEmpty()) throw failure("Dedicated furnace must start empty.");
        });
        var book = OrderBook.forOwner(her);
        var plan = new Plan(key(call, args.name()), id(args.item()), args.count(), products, args.chest(), container,
                args.bench().orElse(null), args.furnace().orElse(null), args.mine().orElse(false));
        return summary(book, book.enqueue(plan));
    }

    @Fn("Orders for this companion here, in priority order. Only the next unfinished order can run.")
    @Example("minecraft.orders()")
    public static List<Summary> orders(ServerCall call) {
        var book = OrderBook.forOwner(call.her());
        return book.list(call.companion(), dimension(call.her())).stream().map(o -> summary(book, o)).toList();
    }

    @Fn("Move an unstarted order to the front. Finish or cancel active work first.")
    @Example("minecraft.prioritize_order('gate')")
    public static void prioritizeOrder(ServerCall call, Named args) {
        OrderBook.forOwner(call.her()).prioritize(key(call, args.name()));
    }

    @Fn("Cancel an order at the owner's request after stopping any script. Existing items and furnace contents stay.")
    @Example("minecraft.cancel_order('gate')")
    public static void cancelOrder(ServerCall call, Named args) {
        var book = OrderBook.forOwner(call.her());
        Id id = key(call, args.name());
        if (book.get(id).finished()) throw invalid("Archive completed orders instead.");
        book.forget(id);
    }

    @Fn("Archive a completed order on request. This removes its duplicate protection.")
    @Example("minecraft.forget_order('gate')")
    public static void forgetOrder(ServerCall call, Named args) {
        var book = OrderBook.forOwner(call.her());
        Id id = key(call, args.name());
        if (!book.get(id).finished()) throw invalid("Stop and cancel unfinished orders instead.");
        book.forget(id);
    }

    private static Review review(ServerCall call, OrderBook book, Order o, boolean advance) {
        var her = call.her();
        var p = o.plan;
        Item base = item(p.item());
        int held = count(her, base);
        int stored = contents(box(her, p.chest(), p.container()), new ItemStack(base));
        var counts = p.products().stream().map(product -> count(her, item(product.item()))).toList();
        if (advance && !o.finished()) {
            if (!o.started() && p.furnace() != null && !furnace(her, p.furnace(), base).isEmpty()) {
                throw failure("Furnace changed before this order started.");
            }
            book.reconcile(o, held, stored, counts);
        }
        int missing = o.stocked() ? 0 : Math.max(0, p.count() - held);
        int raw = 0;
        int coal = 0;
        if (missing > 0 && p.furnace() != null) {
            var f = furnace(her, p.furnace(), base);
            raw = f.getItem(2).getCount();
            coal = f.getItem(1).getCount();
        }
        return new Review(summary(book, o), held, stored, o.initial(), counts, packSpace(call), missing,
                p.furnace() == null ? 0 : Math.max(0, (missing - raw + 7) / 8 - coal), o.finished() && o.matches(held, stored, counts));
    }

    @Fn("Read the current backpack and destination. Finished is historical, verified rechecks exact counts now.")
    @Example("minecraft.inspect_order('gate')")
    public static Review inspectOrder(ServerCall call, Named args) {
        var book = OrderBook.forOwner(call.her());
        return review(call, book, book.get(key(call, args.name())), false);
    }

    @Fn("Reconcile an order and suggest the next step from actual counts. Normally use minecraft.run_order.")
    @Example("minecraft.order_step('gate')")
    public static Phase orderStep(ServerCall call, Named args) {
        var her = call.her();
        var book = OrderBook.forOwner(her);
        var o = book.get(key(call, args.name()));
        var p = o.plan;
        var r = review(call, book, o, true);
        if (o.finished()) return phase(her, r, r.verified() ? "done" : "changed", p.item(), 0, p.chest());
        if (o.made() < p.products().size() && r.emptySlots() < 1) throw failure("Free a backpack slot for the next product.");
        if (o.stocked()) {
            if (o.made() < p.products().size()) {
                Product product = p.products().get(o.made());
                return phase(her, r, "craft", product.item(), 1, p.table());
            }
            return phase(her, r, "deposit", p.item(), p.surplus() - o.put(), p.chest());
        }
        Item base = item(p.item());
        if (p.furnace() != null) {
            var f = furnace(her, p.furnace(), base);
            int input = f.getItem(0).getCount(), output = f.getItem(2).getCount(), fuel = f.getItem(1).getCount();
            if (input + output > r.missing()) throw failure("Furnace has excess stock. Review it before resuming.");
            if (input == 0 && output > 0) return phase(her, r, "take", p.item(), output, p.furnace());
            if (input > 0) {
                if (her.level().getBlockState(p.furnace()).getValue(BlockStateProperties.LIT) || fuel > 0) {
                    return phase(her, r, "wait", p.item(), input, p.furnace());
                }
                int need = (input + 7) / 8;
                if (count(her, Items.COAL) < need) return fetch(her, p, r, Items.COAL, need - count(her, Items.COAL));
                return phase(her, r, "fuel", id(Items.COAL), need, p.furnace());
            }
        }
        if (p.furnace() == null) return fetch(her, p, r, base, r.missing());
        var raw = RAW.get(base);
        int batch = Math.min(64, r.missing());
        if (count(her, raw) < batch) return fetch(her, p, r, raw, batch - count(her, raw));
        int coal = (batch + 7) / 8 - count(her, Items.COAL);
        if (coal > 0) return fetch(her, p, r, Items.COAL, coal);
        return phase(her, r, "smelt", id(raw), batch, p.furnace());
    }

    private static Phase phase(NumenPlayer her, Review review, String action, String id, int amount, BlockPos at) {
        return new Phase(review, action, id, amount, at, count(her, item(id)));
    }

    private static Phase fetch(NumenPlayer her, Plan p, Review review, Item material, int amount) {
        boolean ore = material == Items.COAL || material == Items.DIAMOND || RAW.containsValue(material);
        return phase(her, review, p.mine() && ore ? "mine" : "need", id(material), amount, p.chest());
    }

    private static void bench(NumenPlayer her, BlockPos pos) {
        if (pos == null) throw failure("Choose a crafting table.");
        ensureLoaded(her, pos);
        if (!her.level().getBlockState(pos).is(Blocks.CRAFTING_TABLE)) throw failure("Crafting table changed.");
    }

    @Fn("Execute one checked station step for this order. Rechecks the station after travel and permission prompts.")
    @Example("minecraft.order_station('gate')")
    public static Pending<Integer> orderStation(ServerCall call, Named args) {
        var her = call.her();
        var book = OrderBook.forOwner(her);
        var o = book.get(key(call, args.name()));
        var phase = orderStep(call, args);
        var target = phase.at();
        ensureLoaded(her, target);
        var site = her.level().getBlockEntity(target);
        var check = new Deed((menu, worker) -> {
            ensureLoaded(worker, target);
            if (worker != her || book.get(key(call, args.name())) != o || worker.level().getBlockEntity(target) != site
                    || !phase.equals(orderStep(call, args))) throw failure("Station, order or inventory changed. Inspect again.");
            return null;
        });
        Item material = item(phase.item());
        if (phase.action().equals("craft")) {
            bench(her, target);
            Product product = o.plan.products().get(o.made());
            return Stations.at(call, target, CraftingMenu.class, "crafting table", List.of(check, new Deed((menu, worker) -> {
                bench(worker, target);
                if (book.get(key(call, args.name())) != o || !phase.equals(orderStep(call, args))
                        || cost(worker, item(o.plan.item()), material) != product.cost()) throw failure("Craft changed.");
                plainIngredients(worker, recipe(worker, material));
                var result = CraftOps.craft(BuiltInRegistries.ITEM.getKey(material), 1, worker, menu);
                var after = review(call, book, o, true);
                if (result.crafted() != 1 || after.order().made() != phase.review().order().made() + 1) {
                    throw failure("Product or ingredient count not confirmed.");
                }
                return "crafted 1 " + product.item();
            })), () -> 1);
        }
        boolean put = switch (phase.action()) {
            case "deposit", "smelt", "fuel" -> true;
            case "take" -> false;
            default -> throw failure("No station action now: " + phase.action());
        };
        int slot = switch (phase.action()) { case "smelt" -> 0; case "fuel" -> 1; case "take" -> 2; default -> -1; };
        var move = new Move(put, Stacks.Which.exactly(new ItemStack(material)), phase.amount(),
                slot < 0 ? null : new int[]{slot}, null, false, new Moved());
        int before = count(her, material);
        return Stations.at(call, target, slot < 0 ? ChestMenu.class : AbstractFurnaceMenu.class,
                slot < 0 ? "container" : "furnace", List.of(check, move, new Deed((menu, worker) -> {
                    int moved = move.moved().count();
                    if (book.get(key(call, args.name())) != o || moved <= 0 || moved > phase.amount()
                            || count(worker, material) != before + (put ? -moved : moved)) throw failure("Transfer mismatch.");
                    var after = review(call, book, o, true);
                    if (phase.action().equals("deposit") && after.order().put() != phase.review().order().put() + moved) {
                        throw failure("Check the chest before resuming.");
                    }
                    return null;
                })), () -> move.moved().count());
    }

    public record Ore(@Doc("Ore to check.") BlockPos pos) {}
    @Fn("Check whether the actual selected tool can harvest this ore without using its last eight durability or Silk Touch.")
    @Example("minecraft.ore_ready({x=12,y=40,z=5})")
    public static boolean oreReady(ServerCall call, Ore args) {
        var her = call.her();
        ensureLoaded(her, args.pos());
        var state = her.level().getBlockState(args.pos());
        if (!BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString()
                .matches("minecraft:(deepslate_)?(diamond|coal|iron|copper|gold)_ore")) return false;
        if (her.getBoundingBox().move(0, -1, 0).intersects(new net.minecraft.world.phys.AABB(args.pos()))) return false;
        for (var direction : net.minecraft.core.Direction.values()) {
            var adjacent = args.pos().relative(direction);
            if (!her.level().isInWorldBounds(adjacent) || !her.level().isLoaded(adjacent)) return false;
            var neighbor = her.level().getBlockState(adjacent);
            if (!neighbor.getFluidState().isEmpty() || direction == net.minecraft.core.Direction.UP
                    && neighbor.getBlock() instanceof net.minecraft.world.level.block.FallingBlock) return false;
        }
        var data = Snapshots.of(her);
        var pick = new ToolChoice(data).best(state);
        if (data.creative() || pick.slot() < 0 || pick.slot() >= data.inventory().size()) return false;
        var stack = data.inventory().get(pick.slot());
        return (!stack.isDamageableItem() || stack.getMaxDamage() - stack.getDamageValue() > 8)
                && stack.isCorrectToolForDrops(state)
                && net.minecraft.world.item.enchantment.EnchantmentHelper.getItemEnchantmentLevel(
                net.minecraft.world.item.enchantment.Enchantments.SILK_TOUCH, stack) == 0;
    }
}
