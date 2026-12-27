package com.dwinovo.numen.plugins.minecraft.home;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.plugins.minecraft.SavedDataAccess;
import com.dwinovo.numen.script.ApiError;
import com.dwinovo.numen.script.ErrorKind;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.LevelResource;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 按主人随世界保存的生产队列。工单归指定同伴的背包，不能借另一人的材料或沿用另一维度的炉子。
 * 永久保存已核实的数量，重进仍要核对实物。开始前才记箱内及成品基数，排队的下一单不会提前占用上一单的货。
 */
final class OrderBook extends SavedData {
    static final int LIMIT = 32;
    private static final int MAX_COUNT = 256;
    private final Map<Id, Order> queue = new LinkedHashMap<>();
    private boolean unreadable;

    record Id(UUID worker, String dimension, String name) {}
    record Product(String item, int cost) {}
    record Plan(Id id, String item, int count, List<Product> products, BlockPos chest, String container,
                BlockPos table, BlockPos furnace, boolean mine) {
        Plan {
            products = List.copyOf(products);
            var unique = new HashSet<String>();
            if (id.worker == null || !validId(id.dimension) || !validText(id.name, 48) || !validId(item)
                    || count < 1 || count > MAX_COUNT || products.size() > 16 || !validId(container)
                    || (!container.equals("minecraft:barrel") && !container.equals("minecraft:chest"))
                    || furnace != null && !item.matches("minecraft:(iron|gold|copper)_ingot")
                    || (!products.isEmpty() && table == null) || !validPos(chest) || (table != null && (!validPos(table) || table.equals(chest)))
                    || (furnace != null && (!validPos(furnace) || furnace.equals(chest) || furnace.equals(table)))) {
                throw invalid("Use a distinct name, 1 to 256 units, up to 16 products and separate stations.");
            }
            int spent = 0;
            for (var p : products) {
                if (!validId(p.item) || p.item.equals(item) || !unique.add(p.item) || p.cost < 1 || p.cost > 9) {
                    throw invalid("Use distinct single-output products made entirely from the chosen material.");
                }
                spent += p.cost;
            }
            if (spent > count) throw invalid("Products need " + spent + " units, more than the requested " + count + ".");
        }
        int cost(int n) { return products.stream().limit(n).mapToInt(Product::cost).sum(); }
        int surplus() { return count - cost(products.size()); }
    }

    static final class Order {
        final Plan plan;
        private int initial = -1;
        private List<Integer> originals = List.of();
        private int made;
        private int put;
        // 达到总量后不再自动补齐损失。只接受合成及入箱两侧同时发生的增减，避免中断后重做。
        private int gathered = -1;

        Order(Plan plan) { this.plan = plan; }
        boolean started() { return initial >= 0; }
        boolean stocked() { return gathered >= 0; }
        int made() { return made; }
        int put() { return put; }
        int initial() { return initial; }
        int spent() { return plan.cost(made); }
        int pack() { return gathered - spent() - put; }
        boolean finished() { return stocked() && made == plan.products.size() && put == plan.surplus(); }

        boolean matches(int held, int stored, List<Integer> counts) {
            return started() && stored == initial + put && (!stocked() || held == pack()) && matchesProducts(counts, made);
        }

        private boolean matchesProducts(List<Integer> counts, int n) {
            if (counts.size() != originals.size()) return false;
            for (int i = 0; i < counts.size(); i++) {
                if (counts.get(i) != originals.get(i) + (i < n ? 1 : 0)) return false;
            }
            return true;
        }
    }

    static OrderBook forOwner(NumenPlayer her) {
        var server = her.getServer();
        if (server == null || her.getOwnerUuid() == null) throw failure("Order has no world or owner.");
        String name = "numen_material_orders_" + her.getOwnerUuid();
        var path = server.getWorldPath(LevelResource.ROOT).resolve("data").resolve(name + ".dat");
        OrderBook result = SavedDataAccess.getOrCreate(server.overworld().getDataStorage(), name, path,
                OrderBook::load, OrderBook::new, OrderBook::broken);
        result.check();
        return result;
    }

    Order enqueue(Plan plan) {
        check();
        if (queue.size() >= LIMIT) throw failure("Order book full. Ask before archiving completed work.");
        Order o = new Order(plan);
        if (queue.putIfAbsent(plan.id, o) != null) throw invalid("That order already exists. Inspect it by name.");
        setDirty();
        return o;
    }

    List<Order> list(UUID worker, String dimension) {
        check();
        return queue.values().stream().filter(o -> o.plan.id.worker.equals(worker)
                && o.plan.id.dimension.equals(dimension)).toList();
    }

    Order get(Id id) {
        check();
        var o = queue.get(id);
        if (o == null) throw failure("Unknown order for this companion and dimension. Check minecraft.orders().");
        return o;
    }

    boolean first(Order o) {
        check();
        return queue.values().stream().filter(q -> q.plan.id.worker.equals(o.plan.id.worker) && !q.finished())
                .findFirst().orElse(null) == o;
    }

    void prioritize(Id id) {
        Order chosen = get(id);
        if (chosen.finished()) throw invalid("Completed order.");
        if (queue.values().stream().anyMatch(o -> o != chosen && o.plan.id.worker.equals(id.worker)
                && o.started() && !o.finished())) throw failure("Finish or cancel work in progress before changing priority.");
        var saved = new LinkedHashMap<>(queue);
        queue.clear();
        queue.put(id, chosen);
        queue.putAll(saved);
        setDirty();
    }

    void forget(Id id) {
        check();
        if (queue.remove(id) == null) throw failure("No such order.");
        setDirty();
    }

    // 在每步之前和搬运或合成后调用。只允许一个工序的精确实物变化，脚本不给完成数。
    void reconcile(Order o, int held, int stored, List<Integer> counts) {
        if (!first(o)) throw failure("Run the earliest unfinished order on this companion first, in its dimension.");
        if (stored < 0 || stored > 65536 || held < 0 || held > 65536
                || counts.size() != o.plan.products.size() || counts.stream().anyMatch(n -> n < 0 || n > 65536)) {
            throw failure("Invalid inventory reading.");
        }
        if (!o.started()) {
            o.initial = stored;
            o.originals = List.copyOf(counts);
            setDirty();
        }
        if (o.matches(held, stored, counts)) {
            if (!o.stocked() && held >= o.plan.count) {
                o.gathered = held;
                setDirty();
            }
            return;
        }
        if (o.stocked() && o.made < o.plan.products.size() && stored == o.initial
                && held == o.pack() - o.plan.products.get(o.made).cost && o.matchesProducts(counts, o.made + 1)) {
            o.made++;
            setDirty();
            return;
        }
        int delta = stored - o.initial - o.put;
        if (o.stocked() && o.made == o.plan.products.size() && delta > 0 && o.put + delta <= o.plan.surplus()
                && held == o.pack() - delta && o.matchesProducts(counts, o.made)) {
            o.put += delta;
            setDirty();
            return;
        }
        throw failure("Order stock, products or chest changed. Inspect the order before resuming.");
    }

    @Override public CompoundTag save(CompoundTag root) {
        check();
        var list = new ListTag();
        for (Order o : queue.values()) {
            Plan p = o.plan;
            var t = new CompoundTag();
            t.putUUID("worker", p.id.worker);
            t.putString("dimension", p.id.dimension);
            t.putString("name", p.id.name);
            t.putString("item", p.item);
            t.putInt("count", p.count);
            t.putString("container", p.container);
            t.putLong("pos", p.chest.asLong());
            if (p.table != null) t.putLong("table", p.table.asLong());
            if (p.furnace != null) t.putLong("furnace", p.furnace.asLong());
            t.putBoolean("mine", p.mine);
            var parts = new ListTag();
            for (Product product : p.products) {
                CompoundTag entry = new CompoundTag();
                entry.putString("item", product.item);
                entry.putInt("cost", product.cost);
                parts.add(entry);
            }
            t.put("products", parts);
            t.putInt("initial", o.initial);
            t.putIntArray("originals", o.originals);
            t.putInt("gathered", o.gathered);
            t.putInt("made", o.made);
            t.putInt("put", o.put);
            list.add(t);
        }
        root.putInt("version", 1);
        root.put("orders", list);
        return root;
    }

    static OrderBook load(CompoundTag root) {
        OrderBook result = new OrderBook();
        try {
            if (number(root, "version") != 1) return broken();
            for (Tag raw : entries(root, "orders", LIMIT)) {
                CompoundTag t = (CompoundTag) raw;
                if (!t.hasUUID("worker") || !t.contains("originals", Tag.TAG_INT_ARRAY)) return broken();
                var id = new Id(t.getUUID("worker"), t.getString("dimension"), t.getString("name"));
                var products = new ArrayList<Product>();
                for (Tag part : entries(t, "products", 16)) {
                    var item = (CompoundTag) part;
                    products.add(new Product(item.getString("item"), number(item, "cost")));
                }
                Plan p = new Plan(id, t.getString("item"), number(t, "count"), products,
                        pos(t), t.getString("container"), station(t, "table"), station(t, "furnace"),
                        flag(t, "mine"));
                Order o = result.enqueue(p);
                o.initial = number(t, "initial");
                o.originals = java.util.Arrays.stream(t.getIntArray("originals")).boxed().toList();
                o.gathered = number(t, "gathered");
                o.made = number(t, "made");
                o.put = number(t, "put");
                if (o.initial < -1 || o.initial > 65536 || o.originals.size() != (o.started() ? products.size() : 0)
                        || o.originals.stream().anyMatch(n -> n < 0 || n > 65536)
                        || o.gathered < -1 || o.gathered > 65536 || o.stocked() && (!o.started() || o.gathered < p.count)
                        || o.made < 0 || o.made > products.size() || o.put < 0 || o.put > p.surplus()
                        || !o.stocked() && (o.made != 0 || o.put != 0)
                        || o.put > 0 && o.made < products.size()
                        || o.started() && !o.finished() && result.queue.values().stream().anyMatch(other -> other != o && !other.finished()
                                && other.plan.id.worker.equals(id.worker))) return broken();
            }
            result.setDirty(false);
            return result;
        } catch (IllegalArgumentException | ApiError bad) {
            return broken();
        }
    }

    private static boolean validPos(BlockPos pos) {
        return pos != null && BlockPos.of(pos.asLong()).equals(pos);
    }

    private static boolean validText(String s, int max) {
        return s != null && !s.isBlank() && s.length() <= max && s.equals(s.strip())
                && s.chars().noneMatch(Character::isISOControl);
    }

    private static boolean validId(String s) {
        return validText(s, 256) && s.indexOf(':') > 0 && !s.endsWith(":") && ResourceLocation.tryParse(s) != null;
    }

    private static ListTag entries(CompoundTag tag, String field, int max) {
        if (!(tag.get(field) instanceof ListTag entries) || entries.size() > max
                || (!entries.isEmpty() && entries.getElementType() != Tag.TAG_COMPOUND)) {
            throw new IllegalArgumentException(field);
        }
        return entries;
    }

    private static BlockPos pos(CompoundTag tag) {
        if (!tag.contains("pos", Tag.TAG_LONG)) throw new IllegalArgumentException("pos");
        return BlockPos.of(tag.getLong("pos"));
    }

    static ApiError failure(String message) { return new ApiError(ErrorKind.FAILED, message, null); }
    static ApiError invalid(String message) { return new ApiError(ErrorKind.BAD_ARGUMENT, message, null); }

    private static BlockPos station(CompoundTag t, String key) {
        if (!t.contains(key)) return null;
        if (!t.contains(key, Tag.TAG_LONG)) throw new IllegalArgumentException(key);
        return BlockPos.of(t.getLong(key));
    }
    private static int number(CompoundTag t, String key) {
        if (!t.contains(key, Tag.TAG_INT)) throw new IllegalArgumentException(key);
        return t.getInt(key);
    }
    private static boolean flag(CompoundTag t, String key) {
        if (!t.contains(key, Tag.TAG_BYTE) || (t.getByte(key) != 0 && t.getByte(key) != 1)) throw new IllegalArgumentException(key);
        return t.getBoolean(key);
    }
    private static OrderBook broken() {
        var book = new OrderBook();
        book.unreadable = true;
        return book;
    }
    private void check() {
        if (unreadable) throw failure("Order data unreadable. No writes. Check the world backup.");
    }
}
