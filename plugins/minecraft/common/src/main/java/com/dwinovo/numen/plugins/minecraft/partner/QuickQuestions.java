package com.dwinovo.numen.plugins.minecraft.partner;

import com.dwinovo.numen.api.Questions.LocalQuery;
import com.dwinovo.numen.plugins.minecraft.PlayerInv;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** 只认整句，只读坐标或随身物品。未识别的物品和复合问题留给正常对话。 */
public final class QuickQuestions {
    private QuickQuestions() {}

    private static final Map<String, String> ITEMS = Map.ofEntries(
            Map.entry("火把", "torch"), Map.entry("煤", "coal"), Map.entry("煤炭", "coal"),
            Map.entry("木炭", "charcoal"), Map.entry("铁锭", "iron_ingot"), Map.entry("铁", "iron_ingot"), Map.entry("粗铁", "raw_iron"),
            Map.entry("金锭", "gold_ingot"), Map.entry("钻石", "diamond"), Map.entry("绿宝石", "emerald"),
            Map.entry("圆石", "cobblestone"), Map.entry("石头", "stone"), Map.entry("玻璃", "glass"),
            Map.entry("木棍", "stick"), Map.entry("橡木板", "oak_planks"), Map.entry("橡木原木", "oak_log"),
            Map.entry("泥土", "dirt"), Map.entry("红石粉", "redstone"), Map.entry("小麦", "wheat"),
            Map.entry("小麦种子", "wheat_seeds"), Map.entry("胡萝卜", "carrot"), Map.entry("马铃薯", "potato"),
            Map.entry("面包", "bread"), Map.entry("熟牛排", "cooked_beef"), Map.entry("牛排", "cooked_beef"),
            Map.entry("箭", "arrow"), Map.entry("末影珍珠", "ender_pearl"), Map.entry("黑曜石", "obsidian"),
            Map.entry("铁镐", "iron_pickaxe"), Map.entry("水桶", "water_bucket"), Map.entry("箱子", "chest"));
    private static final Pattern END = Pattern.compile("[？?。!！.]+$");
    private static final String QUANTITY = "(?:多少[个根块份支颗把]?|几[个根块份支颗把])";
    private static final Pattern COUNT = Pattern.compile(
            "(?:(?:请)?(?:帮我)?(?:查|看)(?:下|一下)?)?(?:你|我|我们|咱们)(?:身上|背包里|包里)?"
                    + "(?:现在)?(?:还|一共|总共)?(?:有|剩)" + QUANTITY + "([\\p{IsHan}]{1,8})");
    private static final Pattern AFTER = Pattern.compile(
            "([\\p{IsHan}]{1,8}?)(?:还)?(?:剩|有)" + QUANTITY);
    private static final Pattern LOOKUP = Pattern.compile(
            "(?:(?:请)?帮我)?(?:查一下|查下|数一下|查一查|查查)([\\p{IsHan}]{1,8}?)(?:的)?数量");
    private static final List<Pattern> COUNTS = List.of(COUNT, AFTER, LOOKUP);
    private static final Pattern ENGLISH = Pattern.compile(
            "how many (torches|diamonds|iron ingots|arrows|emeralds|sticks) do (?:i|we|you) have");

    static String item(String value) {
        String known = ITEMS.get(value);
        return known == null ? null : "minecraft:" + known;
    }

    public static LocalQuery match(String question) {
        String topic = topic(question);
        if (topic == null) return null;
        return switch (topic) {
            case "where" -> (owner, her) -> Component.translatable("numen_minecraft.quick.where",
                    owner.blockPosition().toShortString(), her.blockPosition().toShortString(),
                    Math.round(owner.distanceTo(her)));
            case "space" -> (owner, her) -> Component.translatable("numen_minecraft.quick.space",
                    owner.getInventory().items.stream().filter(ItemStack::isEmpty).count(),
                    her.getInventory().items.stream().filter(ItemStack::isEmpty).count());
            default -> (owner, her) -> {
                var item = BuiltInRegistries.ITEM.get(ResourceLocation.tryParse(topic));
                int mine = PlayerInv.count(owner.getInventory(), item);
                int hers = PlayerInv.count(her.getInventory(), item);
                return Component.translatable("numen_minecraft.quick.count",
                        item.getDescription(), mine, hers, mine + hers);
            };
        };
    }

    static String topic(String question) {
        if (question == null || question.length() > 64 || question.isBlank()
                || question.codePoints().anyMatch(Character::isISOControl)) return null;
        String q = END.matcher(question.strip()).replaceFirst("").strip().toLowerCase(Locale.ROOT);
        return switch (q) {
            case "你在哪", "你在哪儿", "你在哪里", "你离我多远", "我们在哪", "我在哪", "我在哪儿",
                    "我的坐标", "你坐标多少", "where are you", "where am i" -> "where";
            case "背包满了吗", "你的背包满了吗", "背包还有多少空位", "背包还有几个空位",
                    "how many empty slots" -> "space";
            default -> count(q);
        };
    }

    private static String count(String q) {
        for (var pattern : COUNTS) {
            var match = pattern.matcher(q);
            if (match.matches()) return item(match.group(1));
        }
        var en = ENGLISH.matcher(q);
        if (!en.matches()) return null;
        return "minecraft:" + switch (en.group(1)) {
            case "torches" -> "torch";
            case "diamonds" -> "diamond";
            case "iron ingots" -> "iron_ingot";
            case "arrows" -> "arrow";
            case "emeralds" -> "emerald";
            case "sticks" -> "stick";
            default -> throw new IllegalStateException();
        };
    }
}
