package com.dwinovo.numen.plugins.minecraft.home;

import com.dwinovo.numen.plugins.minecraft.home.OrderBook.*;
import com.dwinovo.numen.script.ApiError;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class OrderBookTest {
    private static final UUID WORKER = UUID.randomUUID();
    private static final String WORLD = "minecraft:overworld";
    private static final BlockPos EAST = new BlockPos(74, 65, 50);
    private static final List<Product> ARMOR = List.of(new Product("minecraft:iron_helmet", 5),
            new Product("minecraft:iron_chestplate", 8), new Product("minecraft:iron_leggings", 7),
            new Product("minecraft:iron_boots", 4));

    private static Plan iron(String name, int count) {
        return new Plan(new Id(WORKER, WORLD, name), "minecraft:iron_ingot", count, ARMOR, EAST,
                "minecraft:barrel", EAST.west(), EAST.north(), false);
    }

    @Test void reloadedOrderChecksBothSidesAndPreservesInitialArmorAndChest() {
        var book = new OrderBook();
        var p = iron("东门铁甲", 32);
        assertEquals(24, p.cost(4));
        assertEquals(8, p.surplus());
        var o = book.enqueue(p);
        book.reconcile(o, 9, 3, List.of(1,0,0,0));
        assertFalse(o.stocked());
        book.reconcile(o, 32, 3, List.of(1,0,0,0));
        book.reconcile(o, 27, 3, List.of(2,0,0,0));
        var restored = OrderBook.load(book.save(new CompoundTag()));
        var next = restored.get(p.id());
        restored.reconcile(next, 19, 3, List.of(2,1,0,0));
        restored.reconcile(next, 19, 3, List.of(2,1,0,0));
        assertEquals(2, next.made());
        assertThrows(ApiError.class, () -> restored.reconcile(next, 12, 3, List.of(2,1,0,0)));
        assertThrows(ApiError.class, () -> restored.reconcile(next, 19, 3, List.of(2,1,1,0)));
        restored.reconcile(next, 12, 3, List.of(2,1,1,0));
        var all = List.of(2,1,1,1);
        restored.reconcile(next, 8, 3, all);
        assertThrows(ApiError.class, () -> restored.reconcile(next, 8, 11, all));
        restored.reconcile(next, 5, 6, all);
        var more = OrderBook.load(restored.save(new CompoundTag()));
        var last = more.get(p.id());
        assertEquals(3, last.put());
        more.reconcile(last, 0, 11, all);
        var done = OrderBook.load(more.save(new CompoundTag())).get(p.id());
        assertTrue(done.finished());
        assertTrue(done.matches(0,11,all));
        assertFalse(done.matches(0,3,all));
        assertEquals(8, done.put());
        assertThrows(ApiError.class, () -> more.reconcile(last,0,11,all));
    }

    @Test void priorityCancelCargoAndCustomCountSurviveReload() {
        var book = new OrderBook();
        var p = iron("first", 27);
        var a = book.enqueue(p);
        var b = book.enqueue(iron("priority", 25));
        assertThrows(ApiError.class, () -> book.enqueue(p));
        book.prioritize(b.plan.id());
        book.reconcile(b, 1, 0, List.of(0,0,0,0));
        assertThrows(ApiError.class, () -> book.prioritize(p.id()));
        book.forget(b.plan.id());
        assertTrue(book.first(a));
        assertEquals(3, a.plan.surplus());
        var cargo = new Plan(new Id(WORKER,WORLD,"cargo"), "minecraft:bread", 17, List.of(),
                EAST, "minecraft:chest", null, null, false);
        var c = book.enqueue(cargo);
        book.prioritize(cargo.id());
        book.reconcile(c, 22, 1, List.of());
        book.reconcile(c, 5, 18, List.of());
        assertTrue(c.finished());
        book.prioritize(p.id());
        var again = OrderBook.load(book.save(new CompoundTag()));
        assertTrue(again.first(again.get(p.id())));
        assertEquals(2, again.list(WORKER, WORLD).size());
        assertTrue(again.list(UUID.randomUUID(), WORLD).isEmpty());
        assertTrue(again.list(WORKER, "minecraft:the_end").isEmpty());
    }

    @Test void rejectsDamagedStationProgressAndImpossiblePlans() {
        var book = new OrderBook();
        assertThrows(ApiError.class, () -> iron("too little",23));
        assertThrows(ApiError.class, () -> iron("huge",257));
        book.enqueue(iron("valid",24));
        for (var key : List.of("table","mine","pos","worker","originals","made")) {
            var data = book.save(new CompoundTag());
            data.getList("orders", Tag.TAG_COMPOUND).getCompound(0).remove(key);
            var broken = OrderBook.load(data);
            assertThrows(ApiError.class, () -> broken.save(new CompoundTag()), key);
        }
        var bad = book.save(new CompoundTag());
        bad.getList("orders",Tag.TAG_COMPOUND).getCompound(0).putInt("made", 2);
        assertThrows(ApiError.class, () -> OrderBook.load(bad).enqueue(iron("fresh",24)));
    }
}
