package com.dwinovo.numen.plugins.minecraft.describe;

import com.dwinovo.numen.api.NumenApi;
import com.dwinovo.numen.api.Questions;
import com.dwinovo.numen.api.describe.Describer;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.sdk.Doc;
import com.dwinovo.numen.plugins.minecraft.Constants;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.alchemy.PotionUtils;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.block.entity.BannerPattern;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * 原版里"这一叠物品和一件新物品有什么不一样"的回答者,每个说它负责的那几个字段:起的名字与说明、附魔、存着的附魔、里面装着什么、药水、旗帜
 * 图案、头颅的主人、蜂数、用掉的耐久。字段摊在结果里和指认用的几项(item、count、kind)同一层({@link Questions#ITEM})。经插件的门登记
 * ({@link #install}),和模组的回答者同一个写法。回答者只说这一叠和一件新物品不一样的地方,物品的 id 与件数由用的一方写。
 */
public final class ItemDescribers {

    private ItemDescribers() {}

    private static final String NS = Constants.PLUGIN;

    public static void install(NumenApi numen) {
        numen.answer(Questions.ITEM, "display", Describer.of(NS, Display.class, ItemDescribers::display));
        numen.answer(Questions.ITEM, "enchantments", Describer.of(NS, Enchanted.class, ItemDescribers::enchantments));
        numen.answer(Questions.ITEM, "stored_enchantments",
                Describer.of(NS, StoredEnchanted.class, ItemDescribers::storedEnchantments));
        numen.answer(Questions.ITEM, "contents", Describer.of(NS, Contents.class, ItemDescribers::contents));
        numen.answer(Questions.ITEM, "potion", Describer.of(NS, Potion.class, ItemDescribers::potion));
        numen.answer(Questions.ITEM, "banner", Describer.of(NS, Banner.class, ItemDescribers::banner));
        numen.answer(Questions.ITEM, "head", Describer.of(NS, Head.class, ItemDescribers::head));
        numen.answer(Questions.ITEM, "bees", Describer.of(NS, Bees.class, ItemDescribers::bees));
        numen.answer(Questions.ITEM, "durability", Describer.of(NS, Durability.class, ItemDescribers::durability));
    }

    /** 这一代的物品数据是一棵 NBT:容器里装的、旗帜图案、蜂这些在 {@code BlockEntityTag} 里,附魔、名字说明、头颅的主人在物品自己的那一层。 */
    private static final String BLOCK_ENTITY = "BlockEntityTag";

    public record Display(@Doc("The name it was given.") Optional<String> customName,
                          @Doc("The lines of description written on it.") Optional<List<String>> lore) {}

    /** 起的名字与写在物品上的说明;没有的那一项不写。 */
    static Display display(NumenPlayer her, ItemStack stack) {
        Optional<String> name = stack.hasCustomHoverName() ? Optional.of(stack.getHoverName().getString()) : Optional.empty();
        Optional<List<String>> lines = Optional.empty();
        CompoundTag display = stack.getTagElement("display");
        if (display != null) {
            ListTag lore = display.getList("Lore", Tag.TAG_STRING);
            if (!lore.isEmpty()) {
                List<String> read = new ArrayList<>();
                for (int i = 0; i < lore.size(); i++) {
                    Component line = Component.Serializer.fromJson(lore.getString(i));
                    read.add(line == null ? "" : line.getString());
                }
                lines = Optional.of(read);
            }
        }
        return name.isEmpty() && lines.isEmpty() ? null : new Display(name, lines);
    }

    public record Enchanted(@Doc("The enchantments on it, id to level.") Map<String, Integer> enchantments) {}

    /** 物品上的附魔:附魔的 id 到等级。 */
    static Enchanted enchantments(NumenPlayer her, ItemStack stack) {
        Map<String, Integer> levels = levels(stack.getEnchantmentTags());
        return levels == null ? null : new Enchanted(levels);
    }

    public record StoredEnchanted(@Doc("The enchantments kept in it, not yet on anything (an enchanted book), id to level.")
                                  Map<String, Integer> storedEnchantments) {}

    /** 存在物品里、还没附到哪件东西上的附魔(附魔书):附魔的 id 到等级。 */
    static StoredEnchanted storedEnchantments(NumenPlayer her, ItemStack stack) {
        Map<String, Integer> levels = levels(EnchantedBookItem.getEnchantments(stack));
        return levels == null ? null : new StoredEnchanted(levels);
    }

    /** 一组附魔写成"附魔的 id → 等级",按 id 排;没有或是空的是 null。 */
    private static Map<String, Integer> levels(ListTag enchantments) {
        Map<Enchantment, Integer> entries = EnchantmentHelper.deserializeEnchantments(enchantments);
        if (entries.isEmpty()) {
            return null;
        }
        Map<String, Integer> out = new TreeMap<>();
        entries.forEach((enchantment, level) -> out.put(String.valueOf(BuiltInRegistries.ENCHANTMENT.getKey(enchantment)), level));
        return out;
    }

    public record Contents(@Doc("What a container item (a shulker box, a bundle) holds: item id to count, the stacks of one "
            + "item added up.") Map<String, Integer> contents) {}

    /** 物品里装着的东西(潜影盒这类容器物品、收纳袋):物品的 id 到件数,同一种物品的几叠合计,先见先列。 */
    static Contents contents(NumenPlayer her, ItemStack stack) {
        Map<String, Integer> totals = new LinkedHashMap<>();
        CompoundTag container = stack.getTagElement(BLOCK_ENTITY);
        if (container != null) {
            held(container.getList("Items", Tag.TAG_COMPOUND), totals);
        }
        CompoundTag tag = stack.getTag();
        if (tag != null) {
            held(tag.getList("Items", Tag.TAG_COMPOUND), totals);
        }
        return totals.isEmpty() ? null : new Contents(totals);
    }

    private static void held(ListTag items, Map<String, Integer> totals) {
        for (int i = 0; i < items.size(); i++) {
            ItemStack held = ItemStack.of(items.getCompound(i));
            if (!held.isEmpty()) {
                totals.merge(BuiltInRegistries.ITEM.getKey(held.getItem()).toString(), held.getCount(), Integer::sum);
            }
        }
    }

    public record Potion(@Doc("The potion's id, minecraft:strong_healing.") Optional<String> potion,
                         @Doc("The ids of the effects added on top; a bottle with only effects is described here too.")
                         Optional<List<String>> potionEffects) {}

    /** 瓶子里装的是什么(药水、喷溅药水、滞留药水、药箭的物品 id 各只有一个,内容在这里);没有的那一项不写。 */
    static Potion potion(NumenPlayer her, ItemStack stack) {
        CompoundTag tag = stack.getTag();
        if (tag == null || !tag.contains(PotionUtils.TAG_POTION) && !tag.contains(PotionUtils.TAG_CUSTOM_POTION_EFFECTS)) {
            return null;
        }
        net.minecraft.world.item.alchemy.Potion potion = PotionUtils.getPotion(stack);
        Optional<String> id = potion == net.minecraft.world.item.alchemy.Potions.EMPTY ? Optional.empty()
                : Optional.of(BuiltInRegistries.POTION.getKey(potion).toString());
        var custom = PotionUtils.getCustomEffects(stack);
        Optional<List<String>> effects = custom.isEmpty() ? Optional.empty()
                : Optional.of(custom.stream().map(effect -> String.valueOf(BuiltInRegistries.MOB_EFFECT.getKey(effect.getEffect()))).toList());
        return id.isEmpty() && effects.isEmpty() ? null : new Potion(id, effects);
    }

    public record BannerLayer(@Doc("The pattern's id.") String pattern, @Doc("The dye's colour.") String color) {}

    public record Banner(@Doc("The patterns on a banner, from the bottom layer up.") List<BannerLayer> bannerLayers) {}

    static Banner banner(NumenPlayer her, ItemStack stack) {
        CompoundTag entity = stack.getTagElement(BLOCK_ENTITY);
        ListTag patterns = entity == null ? new ListTag() : entity.getList("Patterns", Tag.TAG_COMPOUND);
        if (patterns.isEmpty()) {
            return null;
        }
        List<BannerLayer> layers = new ArrayList<>();
        for (int i = 0; i < patterns.size(); i++) {
            CompoundTag layer = patterns.getCompound(i);
            Holder<BannerPattern> pattern = BannerPattern.byHash(layer.getString("Pattern"));
            layers.add(new BannerLayer(pattern == null ? "unknown"
                    : pattern.unwrapKey().map(key -> key.location().toString()).orElse("unknown"),
                    DyeColor.byId(layer.getInt("Color")).getName()));
        }
        return new Banner(layers);
    }

    public record Head(@Doc("The name of the player a head is of.") Optional<String> headOwner,
                       @Doc("That player's UUID.") Optional<String> headUuid) {}

    /** 头颅是谁的;头颅上没记的那一项不写。 */
    static Head head(NumenPlayer her, ItemStack stack) {
        CompoundTag tag = stack.getTag();
        if (tag == null || !tag.contains("SkullOwner")) {
            return null;
        }
        if (tag.contains("SkullOwner", Tag.TAG_STRING)) {
            return new Head(Optional.of(tag.getString("SkullOwner")), Optional.empty());
        }
        CompoundTag profile = tag.getCompound("SkullOwner");
        return new Head(profile.contains("Name", Tag.TAG_STRING) ? Optional.of(profile.getString("Name")) : Optional.empty(),
                profile.contains("Id", Tag.TAG_INT_ARRAY) ? Optional.of(NbtUtils.loadUUID(profile.get("Id")).toString())
                        : Optional.empty());
    }

    public record Bees(@Doc("How many bees live in a nest or a hive.") int bees) {}

    static Bees bees(NumenPlayer her, ItemStack stack) {
        CompoundTag entity = stack.getTagElement(BLOCK_ENTITY);
        ListTag bees = entity == null ? new ListTag() : entity.getList("Bees", Tag.TAG_COMPOUND);
        return bees.isEmpty() ? null : new Bees(bees.size());
    }

    public record Durability(@Doc("The durability used up.") int durabilityUsed,
                             @Doc("The durability of a new one.") int durabilityMax) {}

    /** 用掉的耐久:已经用掉的与全新时的;没用过的不说。 */
    static Durability durability(NumenPlayer her, ItemStack stack) {
        return stack.isDamaged() ? new Durability(stack.getDamageValue(), stack.getMaxDamage()) : null;
    }
}
