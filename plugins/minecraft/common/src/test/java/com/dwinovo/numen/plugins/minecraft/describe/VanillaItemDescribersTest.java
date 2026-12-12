package com.dwinovo.numen.plugins.minecraft.describe;

import com.dwinovo.numen.api.describe.AnswerText;
import com.mojang.brigadier.exceptions.BuiltInExceptionProvider;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionUtils;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.entity.BannerPattern;
import net.minecraft.world.level.block.entity.BannerPatterns;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 原版的物品回答者说的字段,和它们照 {@link AnswerText} 写在 id 后面的样子。每个回答者只说这一叠和一件新物品不一样的地方:附魔、存着的
 * 附魔、里面装着什么、药水、起的名字与说明、旗帜图案、头颅的主人、蜂数、用掉的耐久;一件白货(空着的潜影盒、没用过的镐、没装东西的
 * 药水瓶)谁也不说话。需要 MC 注册表。
 */
class VanillaItemDescribersTest {

    private static BuiltInExceptionProvider brigadierWords;
    @BeforeAll
    static void boot() {
        brigadierWords = CommandSyntaxException.BUILT_IN_EXCEPTIONS;
        boolean booted;
        try {
            net.minecraft.SharedConstants.tryDetectVersion();
            net.minecraft.server.Bootstrap.bootStrap();
            booted = true;
        } catch (Throwable t) {
            booted = false;
        }
        Assumptions.assumeTrue(booted, "Minecraft could not be bootstrapped headless");
    }

    @AfterAll
    static void restore() {
        CommandSyntaxException.BUILT_IN_EXCEPTIONS = brigadierWords;
    }

    /** 一个回答者说的,照她读到的样子写在这一叠的 id 后面。 */
    private static String label(ItemStack stack, String name, Map<String, Object> said) {
        return AnswerText.of(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(), Map.of(name, said));
    }

    /** 一排物品存成 {@code Items} 那样的一列(每个带 {@code Slot})。 */
    private static ListTag items(ItemStack... stacks) {
        ListTag list = new ListTag();
        for (int slot = 0; slot < stacks.length; slot++) {
            CompoundTag saved = stacks[slot].save(new CompoundTag());
            saved.putByte("Slot", (byte) slot);
            list.add(saved);
        }
        return list;
    }

    /** 没人说话:null 或空表。 */
    private static boolean silent(Map<String, Object> said) {
        return said == null || said.isEmpty();
    }

    @Test
    void anEnchantedSwordSaysItsEnchantmentsByIdAndLevel() {
        ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
        sword.enchant(Enchantments.SHARPNESS, 5);
        sword.enchant(Enchantments.UNBREAKING, 3);
        Map<String, Object> said = VanillaDescribers.enchantments(null, sword);
        assertEquals(Map.of("minecraft:sharpness", 5, "minecraft:unbreaking", 3), said);
        assertEquals("minecraft:diamond_sword[enchantments={minecraft:sharpness=5, minecraft:unbreaking=3}]",
                label(sword, "enchantments", said));
        assertTrue(silent(VanillaDescribers.storedEnchantments(null, sword)), "附在剑上的不是存着的");
    }

    @Test
    void anEnchantedBookSaysWhatItStores() {
        ItemStack book = new ItemStack(Items.ENCHANTED_BOOK);
        EnchantedBookItem.addEnchantment(book, new EnchantmentInstance(Enchantments.MENDING, 1));
        Map<String, Object> said = VanillaDescribers.storedEnchantments(null, book);
        assertEquals(Map.of("minecraft:mending", 1), said);
        assertEquals("minecraft:enchanted_book[stored_enchantments={minecraft:mending=1}]",
                label(book, "stored_enchantments", said));
        assertTrue(silent(VanillaDescribers.enchantments(null, book)));
    }

    @Test
    void aShulkerBoxSaysWhatItHoldsTotalledByItem() {
        ItemStack box = new ItemStack(Items.SHULKER_BOX);
        box.getOrCreateTagElement("BlockEntityTag").put("Items", items(new ItemStack(Items.DIAMOND, 3),
                new ItemStack(Items.DIRT), new ItemStack(Items.DIAMOND, 2)));
        Map<String, Object> said = VanillaDescribers.contents(null, box);
        assertEquals(Map.of("minecraft:diamond", 5, "minecraft:dirt", 1), said);
        assertEquals(List.of("minecraft:diamond", "minecraft:dirt"), List.copyOf(said.keySet()), "先见先列");
        assertEquals("minecraft:shulker_box[contents={minecraft:diamond=5, minecraft:dirt=1}]",
                label(box, "contents", said));
    }

    @Test
    void aBundleSaysWhatItHoldsTheSameWay() {
        ItemStack bundle = new ItemStack(Items.BUNDLE);
        bundle.getOrCreateTag().put("Items", items(new ItemStack(Items.STICK, 4)));
        assertEquals(Map.of("minecraft:stick", 4), VanillaDescribers.contents(null, bundle));
    }

    @Test
    void aPotionSaysWhichPotionItIsAndVariantsKeepTheirOwnIds() {
        ItemStack strong = new ItemStack(Items.POTION);
        PotionUtils.setPotion(strong, Potions.STRONG_HEALING);
        Map<String, Object> said = VanillaDescribers.potion(null, strong);
        assertEquals(Map.of("id", "minecraft:strong_healing"), said);
        assertEquals("minecraft:potion[potion={id=\"minecraft:strong_healing\"}]", label(strong, "potion", said));

        ItemStack poison = new ItemStack(Items.POTION);
        PotionUtils.setPotion(poison, Potions.POISON);
        assertEquals(Map.of("id", "minecraft:poison"), VanillaDescribers.potion(null, poison),
                "物品 id 都是 minecraft:potion,靠这一项分开");
    }

    @Test
    void aPotionWithOnlyAddedEffectsListsThem() {
        ItemStack brewed = new ItemStack(Items.POTION);
        PotionUtils.setCustomEffects(brewed, List.of(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 200)));
        assertEquals(Map.of("effects", List.of("minecraft:speed")), VanillaDescribers.potion(null, brewed));
    }

    @Test
    void aUsedToolSaysHowMuchDurabilityIsGone() {
        ItemStack worn = new ItemStack(Items.DIAMOND_PICKAXE);
        worn.setDamageValue(12);
        Map<String, Object> said = VanillaDescribers.durability(null, worn);
        assertEquals(Map.of("used", 12, "max", worn.getMaxDamage()), said);
        assertEquals("minecraft:diamond_pickaxe[durability={used=12, max=" + worn.getMaxDamage() + "}]",
                label(worn, "durability", said));
    }

    @Test
    void aNameAndLoreAreSaidAsTheyRead() {
        ItemStack named = new ItemStack(Items.DIAMOND_PICKAXE);
        named.setHoverName(Component.literal("Dig"));
        assertEquals(Map.of("name", "Dig"), VanillaDescribers.display(null, named));
        ListTag lore = new ListTag();
        lore.add(StringTag.valueOf(Component.Serializer.toJson(Component.literal("old"))));
        lore.add(StringTag.valueOf(Component.Serializer.toJson(Component.literal("sharp"))));
        named.getOrCreateTagElement("display").put("Lore", lore);
        Map<String, Object> said = VanillaDescribers.display(null, named);
        assertEquals(Map.of("name", "Dig", "lore", List.of("old", "sharp")), said);
        assertEquals("minecraft:diamond_pickaxe[display={name=\"Dig\", lore={\"old\", \"sharp\"}}]",
                label(named, "display", said));
    }

    @Test
    void aBannerListsItsLayersFromTheBottom() {
        ItemStack banner = new ItemStack(Items.WHITE_BANNER);
        CompoundTag layer = new CompoundTag();
        layer.putString("Pattern", BuiltInRegistries.BANNER_PATTERN.get(BannerPatterns.STRIPE_BOTTOM).getHashname());
        layer.putInt("Color", DyeColor.RED.getId());
        ListTag layers = new ListTag();
        layers.add(layer);
        banner.getOrCreateTagElement("BlockEntityTag").put("Patterns", layers);
        Map<String, Object> said = VanillaDescribers.banner(null, banner);
        assertEquals(Map.of("layers", List.of(Map.of("pattern", "minecraft:stripe_bottom", "color", "red"))), said);
        assertEquals("minecraft:white_banner[banner={layers={{pattern=\"minecraft:stripe_bottom\", color=\"red\"}}}]",
                label(banner, "banner", said));
    }

    @Test
    void aHeadSaysWhoseItIsAndAHiveHowManyBees() {
        ItemStack head = new ItemStack(Items.PLAYER_HEAD);
        head.getOrCreateTag().putString("SkullOwner", "Notch");
        Map<String, Object> whose = VanillaDescribers.head(null, head);
        assertEquals(Map.of("owner", "Notch"), whose);
        assertEquals("minecraft:player_head[head={owner=\"Notch\"}]", label(head, "head", whose));

        ItemStack nest = new ItemStack(Items.BEE_NEST);
        ListTag bees = new ListTag();
        bees.add(new CompoundTag());
        bees.add(new CompoundTag());
        nest.getOrCreateTagElement("BlockEntityTag").put("Bees", bees);
        Map<String, Object> counted = VanillaDescribers.bees(null, nest);
        assertEquals(Map.of("count", 2), counted);
        assertEquals("minecraft:bee_nest[bees={count=2}]", label(nest, "bees", counted));
    }

    /** 和一件新物品没有区别的一叠,九个回答者都不说话:没有物品数据的就是白货。 */
    @Test
    void aPlainItemGetsNoAnswerFromAnyOfThem() {
        for (ItemStack plain : List.of(new ItemStack(Items.DIRT, 5), new ItemStack(Items.SHULKER_BOX),
                new ItemStack(Items.DIAMOND_PICKAXE), new ItemStack(Items.POTION), new ItemStack(Items.ENCHANTED_BOOK),
                new ItemStack(Items.BUNDLE), new ItemStack(Items.WHITE_BANNER), new ItemStack(Items.PLAYER_HEAD),
                new ItemStack(Items.BEE_NEST))) {
            String which = plain.toString();
            assertTrue(silent(VanillaDescribers.display(null, plain)), which);
            assertTrue(silent(VanillaDescribers.enchantments(null, plain)), which);
            assertTrue(silent(VanillaDescribers.storedEnchantments(null, plain)), which);
            assertTrue(silent(VanillaDescribers.contents(null, plain)), which);
            assertTrue(silent(VanillaDescribers.potion(null, plain)), which);
            assertTrue(silent(VanillaDescribers.banner(null, plain)), which);
            assertTrue(silent(VanillaDescribers.head(null, plain)), which);
            assertTrue(silent(VanillaDescribers.bees(null, plain)), which);
            assertTrue(silent(VanillaDescribers.durability(null, plain)), which);
        }
    }
}
