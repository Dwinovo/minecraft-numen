package com.dwinovo.numen.plugins.minecraft.tools;

import com.dwinovo.numen.api.sdk.Doc;
import com.dwinovo.numen.plugins.minecraft.Constants;
import com.dwinovo.numen.script.ApiError;
import com.dwinovo.numen.script.ErrorKind;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * 按玩家语言里的名字找物品({@code minecraft.lookup_item}):名字取自物品注册表加当前的语言文件,所以只有客户端知道玩家看到的是什么字;
 * 这个函数在主人的客户端上执行,用的是那台客户端的语言。
 */
public final class ItemNames {

    /** 一次交回的物品条数上限:答复要装进脚本与大模型的上下文;超出的条数在 {@link Matches#omitted} 里如实说。 */
    public static final int MAX_MATCHES = 20;

    public static final int MAX_KEYWORDS = 8;
    public static final int MAX_PER_KEYWORD = 64;

    private ItemNames() {}

    /** 一样名字对得上的物品。 */
    @Doc("An item whose name matches.")
    public record Match(@Doc("The item id; every function that takes an item accepts it.") String item,
                        @Doc("Its name in your owner's language, as they read it in the game.") String name) {}

    /** 一次查询的结果。 */
    @Doc("The items whose name matches, best match first.")
    public record Matches(List<Match> items,
                          @Doc("How many more matched but are not listed; absent when all are listed.")
                          Optional<Integer> omitted) {}

    /** 在注册表里的每样物品中找名字(或 id)含这段字的,用此刻这台机器的语言。 */
    public static Matches find(String query) {
        return find(query, registry());
    }

    private static Stream<Match> registry() {
        return BuiltInRegistries.ITEM.stream().filter(item -> item != Items.AIR).map(ItemNames::entry);
    }

    private static Match entry(Item item) {
        String id = BuiltInRegistries.ITEM.getKey(item).toString();
        try {
            return new Match(id, item.getDescription().getString());
        } catch (RuntimeException broken) {
            // 模组物品的名字坏了也还能按 id 找它。
            Constants.LOG.debug("[numen-items] cannot read the name of {}: {}", id, broken.toString());
            return new Match(id, "");
        }
    }

    @Doc("Matches for one keyword.")
    public record ItemGroup(String keyword, List<Match> items,
                            @Doc("How many other items matched, if any.") Optional<Integer> omitted,
                            @Doc("The id to use for an exact id or a single match; absent for ambiguity or no matches.")
                            Optional<String> resolved) {}

    public static List<ItemGroup> search(List<String> keywords, String namespace, int limit) {
        return search(keywords, namespace, limit, registry());
    }

    /** 每批只取一遍物品名。唯一命中要算上没列出的条目，截成一条不等于唯一。 */
    static List<ItemGroup> search(List<String> keywords, String namespace, int limit, Stream<Match> candidates) {
        if (keywords.isEmpty() || keywords.size() > MAX_KEYWORDS || keywords.stream().anyMatch(String::isBlank)) {
            throw new ApiError(ErrorKind.BAD_ARGUMENT, "give 1 to " + MAX_KEYWORDS + " nonblank keywords", null);
        }
        if (limit < 1 || limit > MAX_PER_KEYWORD) {
            throw new ApiError(ErrorKind.BAD_ARGUMENT, "limit must be 1 to " + MAX_PER_KEYWORD, null);
        }
        String mod = namespace.strip().toLowerCase(Locale.ROOT);
        List<Match> pool = candidates.filter(m -> mod.isEmpty() || m.item().startsWith(mod + ":")).toList();
        return keywords.stream().map(word -> {
            Matches matches = find(word, pool.stream(), limit);
            String id = exactId(word);
            Optional<String> resolved = matches.items().stream().map(Match::item).filter(id::equals).findFirst();
            if (matches.items().size() == 1 && matches.omitted().isEmpty()) {
                resolved = Optional.of(matches.items().get(0).item());
            }
            return new ItemGroup(word, matches.items(), matches.omitted(), resolved);
        }).toList();
    }

    private static String exactId(String raw) {
        String id = raw.strip().toLowerCase(Locale.ROOT);
        return id.contains(":") ? id : "minecraft:" + id;
    }

    private static String normalized(String text) {
        return text.toLowerCase(Locale.ROOT).replace(' ', '_').replace('-', '_');
    }

    /**
     * 对着一串(id, 名字)排出最贴的:精确 id、名字整个就是这段字、名字以它开头、名字里含它、id 里含它,依次靠前;同一档按名字、id 排。
     * 大小写不计。
     */
    static Matches find(String query, Stream<Match> candidates) {
        return find(query, candidates, MAX_MATCHES);
    }

    private static Matches find(String query, Stream<Match> candidates, int limit) {
        record Ranked(Match match, int rank) {}
        String wanted = normalized(query.strip());
        String exact = exactId(query);
        List<Match> all = candidates
                .map(m -> new Ranked(m, rank(wanted, exact, m)))
                .filter(row -> row.rank() >= 0)
                .sorted(Comparator.comparingInt(Ranked::rank).thenComparing(row -> row.match().name())
                        .thenComparing(row -> row.match().item()))
                .map(Ranked::match).toList();
        int omitted = Math.max(0, all.size() - limit);
        return new Matches(all.subList(0, all.size() - omitted),
                omitted == 0 ? Optional.empty() : Optional.of(omitted));
    }

    /** 确切的 id 优先。空的一段字什么也对不上。 */
    private static int rank(String wanted, String exact, Match m) {
        if (wanted.isEmpty()) {
            return -1;
        }
        if (m.item().equals(exact)) {
            return 0;
        }
        String name = normalized(m.name());
        if (name.equals(wanted)) {
            return 1;
        }
        if (name.startsWith(wanted)) {
            return 2;
        }
        if (name.contains(wanted)) {
            return 3;
        }
        return normalized(m.item()).contains(wanted) ? 4 : -1;
    }
}
