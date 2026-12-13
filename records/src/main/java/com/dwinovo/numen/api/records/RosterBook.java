package com.dwinovo.numen.api.records;

import com.dwinovo.numen.api.db.Reads;
import com.dwinovo.numen.api.db.Rows;
import com.dwinovo.numen.api.db.Schema;
import com.dwinovo.numen.api.db.Step;
import com.dwinovo.numen.api.db.Tx;
import com.dwinovo.numen.api.db.Upsert;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;

/**
 * 同伴名册:这个世界里存在哪些同伴、各是谁的、名字、她上次在哪、穿什么皮肤、是否被留在外面。一只同伴一行,列都摊开;
 * 另有一张只有一行的表存这个世界的身份({@code worldId}),一张表存每只同伴选定的设置(同伴、设置的标识、选了哪一项,都是不透明的文本)。本账不认识游戏里的任何类型:维度是它的标识文本,位置是三个整数,
 * 皮肤是不透明的文本,"留在外面"的原因种类是个短文本({@code outside_why} 为空就是没被留在外面)。
 *
 * <p>同伴用一段不透明的文本标识(她的 UUID 的文本)。写操作都接 {@link Tx},读操作都接 {@link Reads}。
 */
public final class RosterBook {

    /** 部件名,版本表按它记。 */
    public static final String COMPONENT = "roster";

    /** 世界身份表里唯一一行的键。 */
    private static final String WORLD_KEY = "world";

    /**
     * 本账的库结构:第 1 步建表,第 2 步是 {@code legacyImport}——表建好之后跑一次、把有数据库以前的名册带进来的那一步。
     * 本账不认识那些旧数据在哪、什么格式;步骤的位置固定在这里,所以已经发出去的库不会再跑它。第 3 步去掉 {@code task_name}、
     * {@code task_lua} 两列:已经发出去的库里,第 1 步建的表带着这两列。第 1 步建的是现在的列——第 2 步写进来的行是现在的样子,
     * 表得先是这个样子;新建的库里第 3 步无事可做。第 4 步建存设置的表。
     */
    public static Schema schema(Step legacyImport) {
        return new Schema(COMPONENT, List.of(Step.sql(
                "CREATE TABLE IF NOT EXISTS roster_entries ("
                        + "companion VARCHAR(64) NOT NULL PRIMARY KEY, owner VARCHAR(64) NOT NULL, name VARCHAR(255) NOT NULL, "
                        + "dimension VARCHAR(255) NOT NULL, x INT NOT NULL, y INT NOT NULL, z INT NOT NULL, "
                        + "skin_value TEXT NOT NULL, skin_sig TEXT NOT NULL, skin_ref TEXT NOT NULL, "
                        + "outside_why VARCHAR(16), outside_reason TEXT NOT NULL, left_at BIGINT)",
                "CREATE TABLE IF NOT EXISTS roster_world ("
                        + "slot VARCHAR(16) NOT NULL PRIMARY KEY, world_id VARCHAR(64) NOT NULL)"),
                legacyImport,
                tx -> {
                    tx.dropColumn("roster_entries", "task_name");
                    tx.dropColumn("roster_entries", "task_lua");
                },
                Step.sql("CREATE TABLE IF NOT EXISTS roster_options ("
                        + "companion VARCHAR(64) NOT NULL, option_id VARCHAR(128) NOT NULL, picked VARCHAR(128) NOT NULL, "
                        + "PRIMARY KEY (companion, option_id))")));
    }

    /**
     * 一只同伴的一行。
     *
     * @param dimension     她上次所在维度的标识
     * @param outsideWhy    被留在外面的原因种类;空 = 没被留在外面
     * @param outsideReason 服务器请出去时说的理由;别的原因是空串
     * @param leftAt        主人下令她下线那一刻的游戏刻;空 = 没有这回事
     */
    public record Row(String companion, String owner, String name, String dimension, int x, int y, int z,
                      String skinValue, String skinSig, String skinRef,
                      Optional<String> outsideWhy, String outsideReason, OptionalLong leftAt) {
    }

    private RosterBook() {
    }

    /** 放进一只同伴;同一只已有就整行换掉。 */
    public static void put(Tx tx, Row row) {
        Upsert.into("roster_entries").key("companion", row.companion())
                .set("owner", row.owner()).set("name", row.name()).set("dimension", row.dimension())
                .set("x", row.x()).set("y", row.y()).set("z", row.z())
                .set("skin_value", row.skinValue()).set("skin_sig", row.skinSig()).set("skin_ref", row.skinRef())
                .set("outside_why", row.outsideWhy().orElse(null)).set("outside_reason", row.outsideReason())
                .set("left_at", row.leftAt().isPresent() ? row.leftAt().getAsLong() : null)
                .apply(tx);
    }

    /** 把她从名册里去掉,她选定的设置一并去掉;真有名册上的这一行才返回 true。 */
    public static boolean remove(Tx tx, String companion) {
        tx.update("DELETE FROM roster_options WHERE companion = ?", companion);
        return tx.update("DELETE FROM roster_entries WHERE companion = ?", companion) > 0;
    }

    /** 她选定了这一项设置的这一个选项(换掉已有的)。 */
    public static void setOption(Tx tx, String companion, String optionId, String picked) {
        Upsert.into("roster_options").key("companion", companion).key("option_id", optionId)
                .set("picked", picked).apply(tx);
    }

    /** 全部同伴选定的设置:同伴的标识 → (设置的标识 → 选项)。组装的一方开服时和名册一起整张读进内存。 */
    public static Map<String, Map<String, String>> options(Reads reads) {
        Map<String, Map<String, String>> out = new HashMap<>();
        for (String[] row : reads.query("SELECT companion, option_id, picked FROM roster_options ORDER BY companion, option_id",
                r -> new String[] {r.getString("companion"), r.getString("option_id"), r.getString("picked")})) {
            out.computeIfAbsent(row[0], key -> new HashMap<>()).put(row[1], row[2]);
        }
        return out;
    }

    /** 全部同伴,按标识排:组装的一方开服时整张读进内存。 */
    public static List<Row> all(Reads reads) {
        return reads.query("SELECT companion, owner, name, dimension, x, y, z, skin_value, skin_sig, skin_ref, "
                + "outside_why, outside_reason, left_at FROM roster_entries ORDER BY companion", RosterBook::row);
    }

    /** 这个世界的身份;从没存过是空。 */
    public static Optional<String> worldId(Reads reads) {
        return reads.queryOne("SELECT world_id FROM roster_world WHERE slot = ?", r -> r.getString("world_id"), WORLD_KEY);
    }

    /** 存下这个世界的身份(换掉已有的)。 */
    public static void setWorldId(Tx tx, String worldId) {
        Upsert.into("roster_world").key("slot", WORLD_KEY).set("world_id", worldId).apply(tx);
    }

    private static Row row(Rows r) {
        return new Row(r.getString("companion"), r.getString("owner"), r.getString("name"), r.getString("dimension"),
                r.getInt("x"), r.getInt("y"), r.getInt("z"), r.getString("skin_value"), r.getString("skin_sig"),
                r.getString("skin_ref"),
                Optional.ofNullable(r.getString("outside_why")), r.getString("outside_reason"),
                r.isNull("left_at") ? OptionalLong.empty() : OptionalLong.of(r.getLong("left_at")));
    }
}
