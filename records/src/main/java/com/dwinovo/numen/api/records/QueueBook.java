package com.dwinovo.numen.api.records;

import com.dwinovo.numen.api.db.Reads;
import com.dwinovo.numen.api.db.Rows;
import com.dwinovo.numen.api.db.Schema;
import com.dwinovo.numen.api.db.Step;
import com.dwinovo.numen.api.db.Tx;
import com.dwinovo.numen.api.db.Upsert;

import java.util.Collection;
import java.util.List;

/**
 * 等她处理的事:每只同伴一个队列,条目带 {@code seq}。{@code seq} 按同伴严格递增,<b>删掉条目之后也不复用</b>:
 * 靠一张记着"这个同伴发出过的最后一个编号"的计数表,而不是看现有条目的最大值。客户端据编号认出
 * 同一条:快照里的、之后通知来的,不会把一个新条目当成手里已有的旧编号。{@code type} 与 {@code body} 对本类是不透明的文本。
 *
 * <p>同伴用一段不透明的文本标识(她的 UUID 的文本)。写操作都接 {@link Tx},读操作都接 {@link Reads}。
 */
public final class QueueBook {

    /** 部件名,版本表按它记。 */
    public static final String COMPONENT = "queue";

    public static final Schema SCHEMA = new Schema(COMPONENT, List.of(Step.sql(
            "CREATE TABLE IF NOT EXISTS queue_entries ("
                    + "companion VARCHAR(64) NOT NULL, seq BIGINT NOT NULL, type VARCHAR(64) NOT NULL, body TEXT NOT NULL, "
                    + "PRIMARY KEY (companion, seq))",
            "CREATE TABLE IF NOT EXISTS queue_counters ("
                    + "companion VARCHAR(64) PRIMARY KEY, last_seq BIGINT NOT NULL)")));

    /** 队列里的一条。 */
    public record Entry(long seq, String type, String body) {
    }

    private QueueBook() {
    }

    /** 往队列里放一条,返回它的 {@code seq}(这个同伴发出的下一个编号,从 1 起)。 */
    public static long push(Tx tx, String companion, String type, String body) {
        long seq = tx.queryOne("SELECT last_seq FROM queue_counters WHERE companion = ?",
                r -> r.getLong("last_seq"), companion).orElse(0L) + 1;
        Upsert.into("queue_counters").key("companion", companion).set("last_seq", seq).apply(tx);
        tx.update("INSERT INTO queue_entries (companion, seq, type, body) VALUES (?, ?, ?, ?)", companion, seq, type, body);
        return seq;
    }

    /** 同伴队列里的全部条目,升序。 */
    public static List<Entry> all(Reads reads, String companion) {
        return reads.query("SELECT seq, type, body FROM queue_entries WHERE companion = ? ORDER BY seq",
                QueueBook::entry, companion);
    }

    /** 同伴队列里有几条。 */
    public static int count(Reads reads, String companion) {
        return reads.queryOne("SELECT COUNT(*) AS n FROM queue_entries WHERE companion = ?",
                r -> r.getInt("n"), companion).orElseThrow();
    }

    /** 删掉这些编号的条目,返回其中真有的个数;不在队列里的编号被忽略。 */
    public static int remove(Tx tx, String companion, Collection<Long> seqs) {
        int removed = 0;
        for (long seq : seqs) {
            removed += tx.update("DELETE FROM queue_entries WHERE companion = ? AND seq = ?", companion, seq);
        }
        return removed;
    }

    /** 同伴的队列与她的计数:人没了,编号也就不必再保留。 */
    public static void forget(Tx tx, String companion) {
        tx.update("DELETE FROM queue_entries WHERE companion = ?", companion);
        tx.update("DELETE FROM queue_counters WHERE companion = ?", companion);
    }

    private static Entry entry(Rows r) {
        return new Entry(r.getLong("seq"), r.getString("type"), r.getString("body"));
    }
}
