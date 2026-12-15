package com.dwinovo.numen.plugins.minecraft.describe;

import com.dwinovo.numen.api.NumenApi;
import com.dwinovo.numen.api.Questions;
import com.dwinovo.numen.api.describe.Describer;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.sdk.Doc;
import com.dwinovo.numen.plugins.minecraft.Constants;
import com.mojang.authlib.GameProfile;
import net.minecraft.util.Util;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.block.entity.BannerPatternLayers;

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

    /**
     * 这一叠上和一件新物品不一样的那个组件的值;没有这个组件、或和新物品的一样(物品自带的默认值:潜影盒带着一个空的容器组件),是 null。
     * 物品的回答者都从这里读,所以一件白货谁也不说话。
     */
    private static <T> T changed(ItemStack stack, DataComponentType<T> type) {
        return stack.getComponentsPatch().get(DataComponentMap.EMPTY, type);
    }

    public record Display(@Doc("The name it was given.") Optional<String> customName,
                          @Doc("The lines of description written on it.") Optional<List<String>> lore) {}

    /** 起的名字与写在物品上的说明;没有的那一项不写。 */
    static Display display(NumenPlayer her, ItemStack stack) {
        Component name = changed(stack, DataComponents.CUSTOM_NAME);
        ItemLore lore = changed(stack, DataComponents.LORE);
        Optional<List<String>> lines = lore == null || lore.lines().isEmpty() ? Optional.empty()
                : Optional.of(lore.lines().stream().map(Component::getString).toList());
        return name == null && lines.isEmpty() ? null
                : new Display(name == null ? Optional.empty() : Optional.of(name.getString()), lines);
    }

    public record Enchanted(@Doc("The enchantments on it, id to level.") Map<String, Integer> enchantments) {}

    /** 物品上的附魔:附魔的 id 到等级。 */
    static Enchanted enchantments(NumenPlayer her, ItemStack stack) {
        Map<String, Integer> levels = levels(changed(stack, DataComponents.ENCHANTMENTS));
        return levels == null ? null : new Enchanted(levels);
    }

    public record StoredEnchanted(@Doc("The enchantments kept in it, not yet on anything (an enchanted book), id to level.")
                                  Map<String, Integer> storedEnchantments) {}

    /** 存在物品里、还没附到哪件东西上的附魔(附魔书):附魔的 id 到等级。 */
    static StoredEnchanted storedEnchantments(NumenPlayer her, ItemStack stack) {
        Map<String, Integer> levels = levels(changed(stack, DataComponents.STORED_ENCHANTMENTS));
        return levels == null ? null : new StoredEnchanted(levels);
    }

    /** 一组附魔写成"附魔的 id → 等级",按 id 排;没有或是空的是 null。 */
    private static Map<String, Integer> levels(ItemEnchantments enchantments) {
        if (enchantments == null || enchantments.isEmpty()) {
            return null;
        }
        Map<String, Integer> out = new TreeMap<>();
        enchantments.entrySet().forEach(entry -> out.put(entry.getKey().getRegisteredName(), entry.getIntValue()));
        return out;
    }

    public record Contents(@Doc("What a container item (a shulker box, a bundle) holds: item id to count, the stacks of one "
            + "item added up.") Map<String, Integer> contents) {}

    /** 物品里装着的东西(潜影盒这类容器物品、收纳袋):物品的 id 到件数,同一种物品的几叠合计,先见先列。 */
    static Contents contents(NumenPlayer her, ItemStack stack) {
        Map<String, Integer> totals = new LinkedHashMap<>();
        ItemContainerContents container = changed(stack, DataComponents.CONTAINER);
        if (container != null) {
            container.nonEmptyItemCopyStream().forEach(held -> count(totals, held));
        }
        BundleContents bundle = changed(stack, DataComponents.BUNDLE_CONTENTS);
        if (bundle != null) {
            bundle.items().forEach(held -> count(totals, held.create()));
        }
        return totals.isEmpty() ? null : new Contents(totals);
    }

    private static void count(Map<String, Integer> totals, ItemStack held) {
        totals.merge(BuiltInRegistries.ITEM.getKey(held.getItem()).toString(), held.getCount(), Integer::sum);
    }

    public record Potion(@Doc("The potion's id, minecraft:strong_healing.") Optional<String> potion,
                         @Doc("The ids of the effects added on top; a bottle with only effects is described here too.")
                         Optional<List<String>> potionEffects) {}

    /** 瓶子里装的是什么(药水、喷溅药水、滞留药水、药箭的物品 id 各只有一个,内容在这里);没有的那一项不写。 */
    static Potion potion(NumenPlayer her, ItemStack stack) {
        PotionContents contents = changed(stack, DataComponents.POTION_CONTENTS);
        if (contents == null) {
            return null;
        }
        Optional<String> id = contents.potion().map(potion -> potion.getRegisteredName());
        Optional<List<String>> effects = contents.customEffects().isEmpty() ? Optional.empty()
                : Optional.of(contents.customEffects().stream().map(effect -> effect.getEffect().getRegisteredName()).toList());
        return id.isEmpty() && effects.isEmpty() ? null : new Potion(id, effects);
    }

    public record BannerLayer(@Doc("The pattern's id.") String pattern, @Doc("The dye's colour.") String color) {}

    public record Banner(@Doc("The patterns on a banner, from the bottom layer up.") List<BannerLayer> bannerLayers) {}

    static Banner banner(NumenPlayer her, ItemStack stack) {
        BannerPatternLayers patterns = changed(stack, DataComponents.BANNER_PATTERNS);
        if (patterns == null || patterns.layers().isEmpty()) {
            return null;
        }
        List<BannerLayer> layers = new ArrayList<>();
        for (BannerPatternLayers.Layer layer : patterns.layers()) {
            layers.add(new BannerLayer(layer.pattern().getRegisteredName(), layer.color().getName()));
        }
        return new Banner(layers);
    }

    public record Head(@Doc("The name of the player a head is of.") Optional<String> headOwner,
                       @Doc("That player's UUID.") Optional<String> headUuid) {}

    /** 头颅是谁的;头颅上没记的那一项不写。 */
    static Head head(NumenPlayer her, ItemStack stack) {
        ResolvableProfile profile = changed(stack, DataComponents.PROFILE);
        if (profile == null) {
            return null;
        }
        // 头颅上没记 UUID 时,原版补的是全零或由名字推出的离线 UUID:这两种不是头颅上记的,不写
        GameProfile partial = profile.partialProfile();
        boolean recorded = !partial.id().equals(Util.NIL_UUID) && !partial.id().equals(UUIDUtil.createOfflinePlayerUUID(partial.name()));
        return new Head(profile.name(), recorded ? Optional.of(partial.id().toString()) : Optional.empty());
    }

    public record Bees(@Doc("How many bees live in a nest or a hive.") int bees) {}

    static Bees bees(NumenPlayer her, ItemStack stack) {
        net.minecraft.world.item.component.Bees bees = changed(stack, DataComponents.BEES);
        return bees == null || bees.bees().isEmpty() ? null : new Bees(bees.bees().size());
    }

    public record Durability(@Doc("The durability used up.") int durabilityUsed,
                             @Doc("The durability of a new one.") int durabilityMax) {}

    /** 用掉的耐久:已经用掉的与全新时的;没用过的不说。 */
    static Durability durability(NumenPlayer her, ItemStack stack) {
        return stack.isDamaged() ? new Durability(stack.getDamageValue(), stack.getMaxDamage()) : null;
    }
}
