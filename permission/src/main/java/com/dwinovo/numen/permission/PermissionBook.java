package com.dwinovo.numen.permission;

import com.dwinovo.numen.api.db.Reads;
import com.dwinovo.numen.api.db.Schema;
import com.dwinovo.numen.api.db.Step;
import com.dwinovo.numen.api.db.Tx;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

/**
 * 权限设置的账:每个(主人,同伴)一份 {@link Settings},拆成行存——档位一行一种动作,名单一行一个名字,按记下的先后编号。
 * 只存和出厂不一样的:档位等于出厂档的那一行没有,名单空的动作没有行,所以全是出厂的同伴一行也没有,
 * "库里的行恰好就是这份设置"在 {@link #replace} 里是先删后写这一件事。出厂档以后换了,没动过的动作跟着换,和从前存档的做法一样。
 *
 * <p>主人与同伴用不透明的文本标识(UUID 的文本);动作与档位存它们的 {@link Verb#word()}、{@link Tier#word()}。
 * 写操作都接 {@link Tx},读操作接 {@link Reads}。
 */
public final class PermissionBook {

    /** 部件名,版本表按它记。 */
    public static final String COMPONENT = "permission";

    private PermissionBook() {
    }

    /**
     * 本账的库结构:第 1 步建表,第 2 步是 {@code legacyImport}——表刚建好之后跑一次、把有数据库以前的数据带进来的那一步。
     * 本账不认识那些旧数据在哪、什么格式;步骤的位置固定在这里,所以已经发出去的库不会再跑它。
     */
    public static Schema schema(Step legacyImport) {
        return new Schema(COMPONENT, List.of(
                Step.sql("CREATE TABLE IF NOT EXISTS permission_tiers ("
                                + "owner VARCHAR(64) NOT NULL, companion VARCHAR(64) NOT NULL, verb VARCHAR(32) NOT NULL, "
                                + "tier VARCHAR(16) NOT NULL, PRIMARY KEY (owner, companion, verb))",
                        "CREATE TABLE IF NOT EXISTS permission_names ("
                                + "owner VARCHAR(64) NOT NULL, companion VARCHAR(64) NOT NULL, verb VARCHAR(32) NOT NULL, "
                                + "seq INTEGER NOT NULL, name TEXT NOT NULL, PRIMARY KEY (owner, companion, verb, seq))"),
                legacyImport));
    }

    /** 这位主人手下这只同伴的设置整份换成 {@code settings}:原有的行全删,再写和出厂不同的那些。 */
    public static void replace(Tx tx, String owner, String companion, Settings settings) {
        forget(tx, owner, companion);
        for (Verb verb : Verb.values()) {
            if (settings.tier(verb) != verb.factory()) {
                tx.update("INSERT INTO permission_tiers (owner, companion, verb, tier) VALUES (?, ?, ?, ?)",
                        owner, companion, verb.word(), settings.tier(verb).word());
            }
            List<String> names = settings.names(verb);
            for (int seq = 0; seq < names.size(); seq++) {
                tx.update("INSERT INTO permission_names (owner, companion, verb, seq, name) VALUES (?, ?, ?, ?, ?)",
                        owner, companion, verb.word(), seq, names.get(seq));
            }
        }
    }

    /**
     * 整张账读出来:主人 → 同伴 → 设置,只有至少有一行的同伴在内(没有行的就是出厂的)。开服时一次读齐。
     *
     * @throws IllegalStateException 库里有此版本不认得的动作或档位:是更新的版本写的,不能悄悄当成出厂的
     */
    public static Map<String, Map<String, Settings>> readAll(Reads reads) {
        Map<String, Map<String, Settings>> out = new LinkedHashMap<>();
        for (Row row : reads.query("SELECT owner, companion, verb, tier FROM permission_tiers ORDER BY owner, companion, verb",
                r -> new Row(r.getString("owner"), r.getString("companion"), r.getString("verb"), r.getString("tier")))) {
            Verb verb = verbOf(row.verb());
            Tier tier = Tier.byWord(row.value());
            if (tier == null) {
                throw new IllegalStateException("Unknown permission tier '" + row.value() + "' stored for verb '" + row.verb() + "'");
            }
            merge(out, row, now -> now.withTier(verb, tier));
        }
        for (Row row : reads.query("SELECT owner, companion, verb, name FROM permission_names ORDER BY owner, companion, verb, seq",
                r -> new Row(r.getString("owner"), r.getString("companion"), r.getString("verb"), r.getString("name")))) {
            Verb verb = verbOf(row.verb());
            merge(out, row, now -> now.withName(verb, row.value()));
        }
        return out;
    }

    /** 这位主人手下这只同伴的全部行。 */
    public static void forget(Tx tx, String owner, String companion) {
        tx.update("DELETE FROM permission_tiers WHERE owner = ? AND companion = ?", owner, companion);
        tx.update("DELETE FROM permission_names WHERE owner = ? AND companion = ?", owner, companion);
    }

    /** 这只同伴在所有主人手下的全部行:她被遣散时用。 */
    public static void forgetCompanion(Tx tx, String companion) {
        tx.update("DELETE FROM permission_tiers WHERE companion = ?", companion);
        tx.update("DELETE FROM permission_names WHERE companion = ?", companion);
    }

    private record Row(String owner, String companion, String verb, String value) {
    }

    private static Verb verbOf(String word) {
        Verb verb = Verb.byWord(word);
        if (verb == null) {
            throw new IllegalStateException("Unknown permission verb '" + word + "' stored");
        }
        return verb;
    }

    private static void merge(Map<String, Map<String, Settings>> out, Row row, UnaryOperator<Settings> change) {
        Map<String, Settings> companions = out.computeIfAbsent(row.owner(), o -> new LinkedHashMap<>());
        companions.put(row.companion(), change.apply(companions.getOrDefault(row.companion(), Settings.FACTORY)));
    }
}
