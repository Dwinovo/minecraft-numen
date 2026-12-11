package com.dwinovo.numen.api.records;

import com.dwinovo.numen.api.db.Reads;
import com.dwinovo.numen.api.db.Rows;
import com.dwinovo.numen.api.db.Schema;
import com.dwinovo.numen.api.db.Step;
import com.dwinovo.numen.api.db.Tx;
import com.dwinovo.numen.api.db.Upsert;

import java.util.List;
import java.util.OptionalLong;

/**
 * 定时:一次性的或每隔一段重复的提醒。本类只存:哪些到点了、数量封顶、到点后怎么顺延,都不归它管。
 * {@code words} 与 {@code setBy} 对本类是不透明的文本({@code setBy} 说是谁定的)。
 *
 * <p>同伴用一段不透明的文本标识(她的 UUID 的文本)。写操作都接 {@link Tx},读操作都接 {@link Reads}。
 */
public final class TimerBook {

    /** 部件名,版本表按它记。 */
    public static final String COMPONENT = "timers";

    /**
     * 本账的库结构:第 1 步建表({@code every} 为 NULL 是只响一次,否则是重复的间隔,刻),第 2 步是 {@code legacyImport}——
     * 表建好之后跑一次、把有数据库以前的数据带进来的那一步。本账不认识那些旧数据在哪、什么格式;步骤的位置固定在这里,
     * 所以已经发出去的库不会再跑它。
     */
    public static Schema schema(Step legacyImport) {
        return new Schema(COMPONENT, List.of(Step.sql(
                "CREATE TABLE IF NOT EXISTS timer_entries ("
                        + "companion VARCHAR(64) NOT NULL, id VARCHAR(255) NOT NULL, due BIGINT NOT NULL, every BIGINT, "
                        + "words TEXT NOT NULL, set_by VARCHAR(255) NOT NULL, PRIMARY KEY (companion, id))"),
                legacyImport));
    }

    /**
     * 一个定时。
     *
     * @param due   到点的绝对游戏刻
     * @param every 重复的间隔(刻);空就是只响一次
     */
    public record Timer(String id, long due, OptionalLong every, String words, String setBy) {
    }

    /** 带上主人的一个定时:{@link #all} 一次读全表时用。 */
    public record Owned(String companion, Timer timer) {
    }

    private TimerBook() {
    }

    /** 放进一个定时;同一只同伴下同编号的已有就整条换掉。 */
    public static void put(Tx tx, String companion, Timer timer) {
        Upsert.into("timer_entries").key("companion", companion).key("id", timer.id())
                .set("due", timer.due()).set("every", timer.every().isPresent() ? timer.every().getAsLong() : null)
                .set("words", timer.words()).set("set_by", timer.setBy()).apply(tx);
    }

    /** 删掉一个;真有这一个才返回 true。 */
    public static boolean remove(Tx tx, String companion, String id) {
        return tx.update("DELETE FROM timer_entries WHERE companion = ? AND id = ?", companion, id) > 0;
    }

    /** 同伴的定时,按到点的先后排(到点相同的按编号)。 */
    public static List<Timer> timers(Reads reads, String companion) {
        return reads.query("SELECT id, due, every, words, set_by FROM timer_entries WHERE companion = ? ORDER BY due, id",
                TimerBook::timer, companion);
    }

    /** 全部同伴的全部定时:组装的一方开服时整张读进内存。 */
    public static List<Owned> all(Reads reads) {
        return reads.query("SELECT companion, id, due, every, words, set_by FROM timer_entries ORDER BY companion, due, id",
                r -> new Owned(r.getString("companion"), timer(r)));
    }

    /** 同伴的全部定时。 */
    public static void forget(Tx tx, String companion) {
        tx.update("DELETE FROM timer_entries WHERE companion = ?", companion);
    }

    private static Timer timer(Rows r) {
        OptionalLong every = r.isNull("every") ? OptionalLong.empty() : OptionalLong.of(r.getLong("every"));
        return new Timer(r.getString("id"), r.getLong("due"), every, r.getString("words"), r.getString("set_by"));
    }
}
