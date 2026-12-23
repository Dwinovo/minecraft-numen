package com.dwinovo.numen.plugins.minecraft.tools;

import com.dwinovo.numen.api.entity.Stacks;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 摆法:哪一格放哪一种、一次合几份。格子收什么由配方说,这里用起了名的一叠代表"id 相同、组件不同"。 */
@Tag("mc")
class CraftPlanTest {

    @BeforeAll
    static void boot() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    private static ItemStack named(Item item, int count) {
        ItemStack stack = new ItemStack(item, count);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal("special"));
        return stack;
    }

    private static Predicate<ItemStack> any(Item... items) {
        return stack -> Arrays.stream(items).anyMatch(stack::is);
    }

    /** 只收起了名的那一种。 */
    private static Predicate<ItemStack> special(Item item) {
        return stack -> stack.is(item) && stack.has(DataComponents.CUSTOM_NAME);
    }

    private static CraftPlan plan(int most, List<Predicate<ItemStack>> cells, ItemStack... carried) {
        return CraftPlan.of(cells, Stacks.kinds(List.of(carried)), most);
    }

    /** 同一种物品、不是配方要的那一种,不算料。 */
    @Test
    void theSameItemWithoutWhatTheCellAsksForDoesNotCount() {
        CraftPlan plan = plan(1, List.of(special(Items.STICK)), new ItemStack(Items.STICK, 64));
        assertEquals(0, plan.times());
        assertEquals(Collections.singletonList(null), plan.kinds());
    }

    /** 一件合格的占不了两格;补上第二件就够。 */
    @Test
    void oneFittingItemFillsOneCellOnly() {
        List<Predicate<ItemStack>> two = List.of(special(Items.DIAMOND_SWORD), special(Items.DIAMOND_SWORD));
        CraftPlan short1 = plan(1, two, new ItemStack(Items.DIAMOND_SWORD), named(Items.DIAMOND_SWORD, 1));
        assertEquals(0, short1.times());
        assertEquals(1, Collections.frequency(short1.kinds(), null));
        assertEquals(1, plan(1, two, named(Items.DIAMOND_SWORD, 1), named(Items.DIAMOND_SWORD, 1)).times());
    }

    /** 挑剔的一格只收煤炭,随便的一格煤炭木炭都收:煤炭归挑剔的那一格,与两格的先后无关。 */
    @Test
    void aCellWithAChoiceLeavesTheOnlyFittingItemToTheOther() {
        Predicate<ItemStack> loose = any(Items.COAL, Items.CHARCOAL);
        Predicate<ItemStack> strict = any(Items.COAL);
        ItemStack coal = new ItemStack(Items.COAL, 5);
        ItemStack charcoal = new ItemStack(Items.CHARCOAL, 3);
        CraftPlan plan = plan(64, List.of(loose, strict), coal, charcoal);
        assertEquals(3, plan.times());
        assertTrue(plan.kinds().get(0).is(Items.CHARCOAL) && plan.kinds().get(1).is(Items.COAL), plan.toString());
        assertEquals(3, plan(64, List.of(strict, loose), coal, charcoal).times());
    }

    /** 让位可以一路传下去:三格各少一种选择,只有一种分法摆得满。 */
    @Test
    void makingRoomGoesThroughSeveralCells() {
        CraftPlan plan = plan(1, List.of(any(Items.COAL, Items.STICK), any(Items.COAL, Items.DIRT), any(Items.COAL)),
                new ItemStack(Items.COAL), new ItemStack(Items.STICK), new ItemStack(Items.DIRT));
        assertEquals(1, plan.times());
        assertEquals(List.of(Items.STICK, Items.DIRT, Items.COAL), plan.kinds().stream().map(ItemStack::getItem).toList());
    }

    /** 两种都行时用没改动过的,哪怕改动过的更多。 */
    @Test
    void plainItemsAreUsedBeforeAlteredOnes() {
        CraftPlan plan = plan(1, List.of(any(Items.STICK)), named(Items.STICK, 9), new ItemStack(Items.STICK));
        assertTrue(!plan.kinds().get(0).has(DataComponents.CUSTOM_NAME), plan.toString());
    }

    /** 一次合几份受三样限制:要的份数、料够几份、一格叠得下几件。 */
    @Test
    void theBatchIsBoundByWhatIsAskedCarriedAndStackable() {
        List<Predicate<ItemStack>> two = List.of(any(Items.STICK), any(Items.STICK));
        assertEquals(4, plan(4, two, new ItemStack(Items.STICK, 64)).times());
        assertEquals(10, plan(64, two, new ItemStack(Items.STICK, 21)).times());
        assertEquals(1, plan(64, List.of(any(Items.MILK_BUCKET)), new ItemStack(Items.MILK_BUCKET),
                new ItemStack(Items.MILK_BUCKET)).times());
    }
}
