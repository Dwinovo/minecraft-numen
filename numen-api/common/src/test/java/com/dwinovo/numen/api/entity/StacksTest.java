package com.dwinovo.numen.api.entity;

import com.dwinovo.numen.api.Questions;
import com.dwinovo.numen.api.agent.scope.Handle;
import com.mojang.brigadier.exceptions.BuiltInExceptionProvider;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 背包里的叠怎么合成"种"、一种怎么写成那句短话:物品与组件都相同才算同一种;有回答者说得出区别的,它说的写在 id 后面,模型靠它把同名的
 * 几种分开。这里登记一个只认"容器里装着什么"的回答者({@code gt_holds}),原版的回答者在 Numen 那边、另有测试。
 */
class StacksTest {

    private static BuiltInExceptionProvider brigadierWords;
    /** 原版的注册表:算一种的记号要把组件照存盘的写法写出来。游戏启动之后才取得到。 */
    private static net.minecraft.core.HolderLookup.Provider REGISTRIES;
    /** 测试用的回答者;这张表是全进程共用的,测完撤掉。 */
    private static Handle holds;

    @BeforeAll
    static void boot() {
        brigadierWords = CommandSyntaxException.BUILT_IN_EXCEPTIONS;
        boolean booted;
        try {
            net.minecraft.SharedConstants.tryDetectVersion();
            net.minecraft.server.Bootstrap.bootStrap();
            REGISTRIES = net.minecraft.data.registries.VanillaRegistries.createLookup();
            booted = true;
        } catch (Throwable t) {
            booted = false;
        }
        Assumptions.assumeTrue(booted, "Minecraft could not be bootstrapped headless");
        holds = Questions.ITEM.register("gt_holds", com.dwinovo.numen.api.describe.Describer.<ItemStack>builder()
                .field("gt_holds", com.dwinovo.numen.api.sdk.LuaCodecs.table(), "What it holds.")
                .read((her, stack) -> {
                    Map<String, Object> held = new LinkedHashMap<>();
                    net.minecraft.nbt.CompoundTag entity = stack.getTagElement("BlockEntityTag");
                    if (entity != null) {
                        for (net.minecraft.nbt.Tag inside : entity.getList("Items", 10)) {
                            ItemStack content = ItemStack.of((net.minecraft.nbt.CompoundTag) inside);
                            held.put(BuiltInRegistries.ITEM.getKey(content.getItem()).toString(), content.getCount());
                        }
                    }
                    return held.isEmpty() ? null : Map.of("gt_holds", held);
                }));
    }

    @AfterAll
    static void restore() {
        CommandSyntaxException.BUILT_IN_EXCEPTIONS = brigadierWords;
        if (holds != null) {
            holds.close();
        }
    }

    private static ItemStack boxHolding(int diamonds) {
        ItemStack box = new ItemStack(Items.SHULKER_BOX);
        net.minecraft.nbt.ListTag items = new net.minecraft.nbt.ListTag();
        net.minecraft.nbt.CompoundTag held = new ItemStack(Items.DIAMOND, diamonds).save(new net.minecraft.nbt.CompoundTag());
        held.putByte("Slot", (byte) 0);
        items.add(held);
        box.getOrCreateTagElement("BlockEntityTag").put("Items", items);
        return box;
    }

    @Test
    void stacksWithTheSameItemAndComponentsMergeAndTheOthersStayApart() {
        List<Stacks.Kind> kinds = Stacks.kinds(List.of(new ItemStack(Items.SHULKER_BOX), boxHolding(3),
                new ItemStack(Items.DIRT, 5), new ItemStack(Items.SHULKER_BOX), boxHolding(3), boxHolding(4),
                ItemStack.EMPTY, new ItemStack(Items.DIRT, 2)));
        assertEquals(4, kinds.size());
        assertEquals(Stacks.code(boxHolding(3).copyWithCount(1), REGISTRIES), Stacks.code(kinds.get(1).sample(), REGISTRIES),
                "同一种的叠记号相同,和件数无关");
        assertEquals(4, kinds.stream().map(kind -> Stacks.code(kind.sample(), REGISTRIES)).distinct().count(), "不同的种记号不同");
        assertEquals("minecraft:shulker_box", StackLabel.of(null, kinds.get(0).sample()));
        assertEquals(2, kinds.get(0).count());
        assertEquals("minecraft:shulker_box{\"gt_holds\":{\"minecraft:diamond\":3}}", StackLabel.of(null, kinds.get(1).sample()));
        assertEquals(2, kinds.get(1).count());
        assertEquals("minecraft:dirt", StackLabel.of(null, kinds.get(2).sample()));
        assertEquals(7, kinds.get(2).count());
        assertEquals("minecraft:shulker_box{\"gt_holds\":{\"minecraft:diamond\":4}}", StackLabel.of(null, kinds.get(3).sample()));
    }

    /** 拿哪一叠:主手那一格是它就用它,否则按格号最靠前的那一叠;同一种的各叠都列上,件数合计。 */
    @Test
    void theStackTakenIsTheOneInHandElseTheEarliestSlot() {
        net.minecraft.world.entity.player.Inventory inventory = new net.minecraft.world.entity.player.Inventory(null);
        inventory.setItem(1, new ItemStack(Items.COBBLESTONE, 16));
        inventory.setItem(4, new ItemStack(Items.COBBLESTONE, 16));
        Stacks.Pick pick = Stacks.pick(inventory, Stacks.Which.of(Items.COBBLESTONE)).orElseThrow();
        assertEquals(1, pick.slot(), "主手空着:取靠前的第 1 格,不动第 4 格");
        assertEquals(List.of(1, 4), pick.slots());
        assertEquals(32, pick.count());
        inventory.selected = 4;
        assertEquals(4, Stacks.pick(inventory, Stacks.Which.of(Items.COBBLESTONE)).orElseThrow().slot(),
                "主手那一格就是它");
    }

    /** 点名了一种:只认那一种的叠,排在前面的同名另一种不取;只说物品时取的是靠前的那一种。 */
    @Test
    void aNamedKindTakesOnlyItsOwnStacksPastAnEarlierStackOfTheSameItem() {
        net.minecraft.world.entity.player.Inventory inventory = new net.minecraft.world.entity.player.Inventory(null);
        inventory.setItem(2, new ItemStack(Items.SHULKER_BOX));
        inventory.setItem(5, boxHolding(3));
        inventory.setItem(7, boxHolding(3));
        assertEquals(2, Stacks.pick(inventory, Stacks.Which.of(Items.SHULKER_BOX)).orElseThrow().slot());
        Stacks.Which full = Stacks.Which.exactly(inventory.getItem(5));
        Stacks.Pick pick = Stacks.pick(inventory, full).orElseThrow();
        assertEquals(List.of(5, 7), pick.slots());
        assertEquals(2, pick.count());
        assertEquals("minecraft:shulker_box{\"gt_holds\":{\"minecraft:diamond\":3}}", StackLabel.of(null, pick.sample()));
        assertTrue(full.matches(inventory.getItem(7)));
        assertFalse(full.matches(inventory.getItem(2)), "空盒不是点名的那一种");
        assertTrue(Stacks.pick(inventory, Stacks.Which.exactly(boxHolding(4))).isEmpty(), "身上没有的一种取不到");
    }

    /** 区别落在没有回答者认得的组件值上(custom_data 不同):仍是两种,各有自己的记号,写出来一样。 */
    @Test
    void kindsNobodyTellsApartAreStillTwoKindsAndReadTheSame() {
        ItemStack a = new ItemStack(Items.STICK);
        a.getOrCreateTag().put("custom", tag("a"));
        ItemStack b = new ItemStack(Items.STICK);
        b.getOrCreateTag().put("custom", tag("b"));
        List<Stacks.Kind> kinds = Stacks.kinds(List.of(a, b, a.copy()));
        assertEquals(2, kinds.size());
        assertEquals(2, kinds.get(0).count());
        assertFalse(Stacks.code(kinds.get(0).sample(), REGISTRIES).equals(Stacks.code(kinds.get(1).sample(), REGISTRIES)), "两种的记号不同");
        assertEquals("minecraft:stick", StackLabel.of(null, a));
        assertEquals("minecraft:stick", StackLabel.of(null, b));
    }

    private static net.minecraft.nbt.CompoundTag tag(String v) {
        net.minecraft.nbt.CompoundTag t = new net.minecraft.nbt.CompoundTag();
        t.putString("k", v);
        return t;
    }

    /** 回答者说的字段原样摊在表里;没人说话的一叠是空表,写出来只有 id。回执正文里的写法不带命名空间。 */
    @Test
    void whatTheAnswerersSayIsTheFieldsAndAPlainItemSaysNothing() {
        assertEquals(Map.of(), StackLabel.answers(null, new ItemStack(Items.DIRT)));
        assertEquals("dirt", StackLabel.brief(null, new ItemStack(Items.DIRT)));
        assertEquals(Map.of("gt_holds", Map.of("minecraft:diamond", 3L)), StackLabel.answers(null, boxHolding(3)));
        assertEquals("shulker_box{\"gt_holds\":{\"minecraft:diamond\":3}}", StackLabel.brief(null, boxHolding(3)));
    }
}
