package com.dwinovo.numen.plugins.minecraft.tools;

import com.dwinovo.numen.api.entity.Stacks;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * 一条合成配方的摆法:每一格放带着的哪一种,一格放几件。查配方、数缺料、判合不合得出、定一次合几份、真的往格里放,问的都是这一份,所以
 * 说合得出的就摆得出。
 *
 * <p>一格收不收一样东西只听配方那一格自己的({@code test}),问的是真的一叠(物品与全部组件),不按物品 id 猜。各格抢同一种料时
 * 一起分:已经占住的格能改用别的就让出来(二分图匹配的增广路),所以只要有一种分法摆得满就找得到,与格的先后无关。
 *
 * @param times 一格放几件,即一次合几份;0 是料不够合一份
 * @param kinds 各格放哪一种(一件,组件原样),与配方各格同序;{@code times} 为 0 时是合一份的分法,没分到料的格是 null
 */
record CraftPlan(int times, List<ItemStack> kinds) {

    /**
     * @param cells   配方里要放东西的各格收什么
     * @param carried 能用的料,每种一项
     * @param most    最多合几份(至少 1)
     */
    static CraftPlan of(List<? extends Predicate<ItemStack>> cells, List<Stacks.Kind> carried, int most) {
        Matching matching = new Matching(fits(cells, carried), carried);
        if (most > 1 && !matching.anyCellHasNothing()) {
            List<ItemStack> full = matching.at(most);
            if (!full.contains(null)) {
                return new CraftPlan(most, full);
            }
        }
        List<ItemStack> best = matching.at(1);
        if (best.contains(null)) {
            return new CraftPlan(0, best);  // 缺料按合一份时没分到料的格数报
        }
        // 每格少放几件,原来的摆法一定还成立。low 份能摆满,high 份摆不满,保留能摆满的那份分料。
        int low = 1, high = most;
        while (high - low > 1) {
            int mid = low + (high - low) / 2;
            List<ItemStack> kinds = matching.at(mid);
            if (kinds.contains(null)) {
                high = mid;
            } else {
                low = mid;
                best = kinds;
            }
        }
        return new CraftPlan(low, best);
    }

    /**
     * 各格收得下哪几种料(在 {@code carried} 里的下标)。能用的有几种时先用没有改动过的(没附魔、没起名、没用旧),再先用多的。
     */
    private static int[][] fits(List<? extends Predicate<ItemStack>> cells, List<Stacks.Kind> carried) {
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < carried.size(); i++) {
            order.add(i);
        }
        order.sort(Comparator.comparing((Integer i) -> changed(carried.get(i).sample()))
                .thenComparing(i -> -carried.get(i).count()));
        // 一条配方里要同一样料的几格常是同一个对象,只问一遍
        Map<Predicate<ItemStack>, int[]> asked = new IdentityHashMap<>();
        int[][] fits = new int[cells.size()][];
        for (int cell = 0; cell < fits.length; cell++) {
            fits[cell] = asked.computeIfAbsent(cells.get(cell), rule -> order.stream().mapToInt(Integer::intValue)
                    .filter(i -> rule.test(carried.get(i).sample())).toArray());
        }
        return fits;
    }

    /** 这一叠和新造出来的同一种物品带的东西不一样:改动过。 */
    private static boolean changed(ItemStack stack) {
        return !ItemStack.isSameItemSameTags(stack, new ItemStack(stack.getItem()));
    }

    /** 把各格配给各种料:一格一种,一种料供得起几格就最多配几格。 */
    private static final class Matching {

        private final int[][] fits;
        private final List<Stacks.Kind> carried;
        /** 各格现在用哪一种;-1 是还没有。 */
        private final int[] uses;
        /** 每格放 {@code times} 件时,各种料供得起几格。 */
        private final int[] room;

        Matching(int[][] fits, List<Stacks.Kind> carried) {
            this.fits = fits;
            this.carried = carried;
            this.uses = new int[fits.length];
            this.room = new int[carried.size()];
        }

        boolean anyCellHasNothing() {
            return Arrays.stream(fits).anyMatch(kinds -> kinds.length == 0);
        }

        /** 每格放 {@code times} 件时各格用哪一种;分不到的格是 null。 */
        List<ItemStack> at(int times) {
            Arrays.fill(uses, -1);
            for (int kind = 0; kind < room.length; kind++) {
                Stacks.Kind have = carried.get(kind);
                room[kind] = have.sample().getMaxStackSize() < times ? 0 : have.count() / times;
            }
            List<ItemStack> kinds = new ArrayList<>(Collections.nCopies(fits.length, null));
            for (int cell = 0; cell < fits.length; cell++) {
                give(cell, new boolean[room.length]);
            }
            for (int cell = 0; cell < fits.length; cell++) {
                if (uses[cell] >= 0) {
                    kinds.set(cell, carried.get(uses[cell]).sample());
                }
            }
            return kinds;
        }

        /** 给这一格找一种料:有余量的直接用;都占满了,就让占着的某一格改用别的,把这一份让出来。 */
        private boolean give(int cell, boolean[] tried) {
            for (int kind : fits[cell]) {
                if (room[kind] > 0) {
                    room[kind]--;
                    uses[cell] = kind;
                    return true;
                }
            }
            for (int kind : fits[cell]) {
                if (tried[kind]) {
                    continue;
                }
                tried[kind] = true;
                for (int holder = 0; holder < uses.length; holder++) {
                    if (uses[holder] == kind && give(holder, tried)) {
                        uses[cell] = kind;   // holder 改用了别的,它那一份归这一格
                        return true;
                    }
                }
            }
            return false;
        }
    }
}
