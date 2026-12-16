package com.dwinovo.numen.api.records;

import com.dwinovo.numen.api.db.Reads;
import com.dwinovo.numen.api.db.Rows;
import com.dwinovo.numen.api.db.Schema;
import com.dwinovo.numen.api.db.Step;
import com.dwinovo.numen.api.db.Tx;
import com.dwinovo.numen.api.db.Upsert;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

/**
 * 她的记录:一只同伴有若干会话,其中一个是"当前"的;会话里是一行一行按 {@code seq} 排的记录。
 *
 * <p>{@code seq} 在一个会话里从 1 起、连续、由本类在追加时分配。{@code mark} 是调用方给少数几行贴的标签(比如压缩的分界),
 * 为的是不读整个会话就能找到它们;本类不赋予它任何含义。{@code type} 与 {@code body} 对本类是不透明的文本。
 *
 * <p>同伴用一段不透明的文本标识(她的 UUID 的文本);会话编号由调用方给。写操作都接 {@link Tx},读操作都接 {@link Reads}。
 */
public final class StreamBook {

    /** 部件名,版本表按它记。 */
    public static final String COMPONENT = "stream";

    /** 第一步:建表。 */
    private static final Step TABLES = Step.sql(
            "CREATE TABLE IF NOT EXISTS stream_sessions ("
                    + "id VARCHAR(64) PRIMARY KEY, companion VARCHAR(64) NOT NULL, started_at BIGINT NOT NULL)",
            "CREATE INDEX IF NOT EXISTS stream_sessions_by_companion ON stream_sessions (companion)",
            "CREATE TABLE IF NOT EXISTS stream_current ("
                    + "companion VARCHAR(64) PRIMARY KEY, session VARCHAR(64) NOT NULL)",
            "CREATE TABLE IF NOT EXISTS stream_rows ("
                    + "session VARCHAR(64) NOT NULL, seq BIGINT NOT NULL, ts BIGINT NOT NULL, type VARCHAR(64) NOT NULL, "
                    + "mark VARCHAR(64), body TEXT NOT NULL, PRIMARY KEY (session, seq))",
            "CREATE INDEX IF NOT EXISTS stream_rows_by_mark ON stream_rows (session, mark, seq)");

    /** 第三步:图片表,一张图一行,属于一个会话,与会话同寿命。 */
    private static final Step PICTURES = Step.sql(
            "CREATE TABLE IF NOT EXISTS stream_pictures ("
                    + "id VARCHAR(64) PRIMARY KEY, session VARCHAR(64) NOT NULL, media VARCHAR(64) NOT NULL, "
                    + "data BLOB NOT NULL, stored_at BIGINT NOT NULL)",
            "CREATE INDEX IF NOT EXISTS stream_pictures_by_session ON stream_pictures (session)");

    /**
     * 本账的部件:建表一步,接着是 {@code legacyImport}——表第一次建好之后只跑一次的那一步,把数据库之前的数据带进来,
     * 最后是图片表。步骤的顺序归本账,{@code legacyImport} 认识什么文件本账不知道。
     */
    public static Schema schema(Step legacyImport) {
        return new Schema(COMPONENT, List.of(TABLES, legacyImport, PICTURES));
    }

    /** 一个会话。 */
    public record SessionInfo(String id, long startedAt) {
    }

    /** 一张存着的图:格式、字节,和它属于哪个会话。 */
    public record Picture(String session, String media, byte[] data) {
    }

    /** 读出来的一行。 */
    public record Row(long seq, long ts, String type, String mark, String body) {
    }

    /** 要追加的一行:还没有 {@code seq};{@code mark} 可为 null。 */
    public record NewRow(long ts, String type, String mark, String body) {
    }

    private static final String ROW_COLUMNS = "seq, ts, type, mark, body";

    private StreamBook() {
    }

    /**
     * 给同伴开一个新会话并让它成为她当前的。
     *
     * @throws IllegalArgumentException 这个会话编号已经有了(不论属于谁)
     */
    public static void begin(Tx tx, String companion, String session, long startedAt) {
        if (exists(tx, session)) {
            throw new IllegalArgumentException("Session '" + session + "' already exists");
        }
        tx.update("INSERT INTO stream_sessions (id, companion, started_at) VALUES (?, ?, ?)", session, companion, startedAt);
        Upsert.into("stream_current").key("companion", companion).set("session", session).apply(tx);
    }

    /** 她当前的会话编号;从没开过会话(或已遣散)就是空。 */
    public static Optional<String> current(Reads reads, String companion) {
        return reads.queryOne("SELECT session FROM stream_current WHERE companion = ?",
                r -> r.getString("session"), companion);
    }

    /** 她的全部会话,先开的在前。 */
    public static List<SessionInfo> sessions(Reads reads, String companion) {
        return reads.query("SELECT id, started_at FROM stream_sessions WHERE companion = ? ORDER BY started_at, id",
                r -> new SessionInfo(r.getString("id"), r.getLong("started_at")), companion);
    }

    /**
     * 往会话末尾追加若干行,按给定顺序分配连续的 {@code seq},返回第一行的 {@code seq}。
     *
     * @throws IllegalArgumentException 会话不存在;或 {@code rows} 为空(没有第一行可返回,多半是调用方的错)
     */
    public static long append(Tx tx, String session, List<NewRow> rows) {
        if (rows.isEmpty()) {
            throw new IllegalArgumentException("Nothing to append to session '" + session + "'");
        }
        if (!exists(tx, session)) {
            throw new IllegalArgumentException("Unknown session '" + session + "'");
        }
        long first = lastSeq(tx, session) + 1;
        long seq = first;
        for (NewRow row : rows) {
            tx.update("INSERT INTO stream_rows (session, seq, ts, type, mark, body) VALUES (?, ?, ?, ?, ?, ?)",
                    session, seq++, row.ts(), row.type(), row.mark(), row.body());
        }
        return first;
    }

    /** 会话最后一行的 {@code seq};还没有行就是 0。 */
    public static long lastSeq(Reads reads, String session) {
        return reads.queryOne("SELECT COALESCE(MAX(seq), 0) AS last FROM stream_rows WHERE session = ?",
                r -> r.getLong("last"), session).orElseThrow();
    }

    /** 从 {@code fromSeq}(含)起往后至多 {@code limit} 行,升序。 */
    public static List<Row> from(Reads reads, String session, long fromSeq, int limit) {
        requireLimit(limit);
        return reads.query("SELECT " + ROW_COLUMNS + " FROM stream_rows WHERE session = ? AND seq >= ? ORDER BY seq LIMIT ?",
                StreamBook::row, session, fromSeq, limit);
    }

    /** {@code beforeSeq}(不含)之前紧挨着的至多 {@code limit} 行,返回时升序:界面往回翻页用。 */
    public static List<Row> before(Reads reads, String session, long beforeSeq, int limit) {
        requireLimit(limit);
        List<Row> page = new ArrayList<>(reads.query(
                "SELECT " + ROW_COLUMNS + " FROM stream_rows WHERE session = ? AND seq < ? ORDER BY seq DESC LIMIT ?",
                StreamBook::row, session, beforeSeq, limit));
        Collections.reverse(page);
        return page;
    }

    /** 带这个标签的最后一行。 */
    public static Optional<Row> lastMarked(Reads reads, String session, String mark) {
        return reads.queryOne("SELECT " + ROW_COLUMNS
                + " FROM stream_rows WHERE session = ? AND mark = ? ORDER BY seq DESC LIMIT 1",
                StreamBook::row, session, mark);
    }

    /** 从 {@code fromSeq}(含)起所有带这个标签的行,升序。 */
    public static List<Row> marked(Reads reads, String session, String mark, long fromSeq) {
        return reads.query("SELECT " + ROW_COLUMNS
                + " FROM stream_rows WHERE session = ? AND mark = ? AND seq >= ? ORDER BY seq",
                StreamBook::row, session, mark, fromSeq);
    }

    /**
     * 给会话存一张图;图的编号由调用方起,全表唯一。
     *
     * @throws IllegalArgumentException 会话不存在;或这个编号已经有了(同一张图永远是同一个编号,重存是调用方的错)
     */
    public static void putPicture(Tx tx, String session, String id, String media, byte[] data, long storedAt) {
        if (!exists(tx, session)) {
            throw new IllegalArgumentException("Unknown session '" + session + "'");
        }
        if (tx.queryOne("SELECT id FROM stream_pictures WHERE id = ?", r -> r.getString("id"), id).isPresent()) {
            throw new IllegalArgumentException("Picture '" + id + "' already exists");
        }
        tx.update("INSERT INTO stream_pictures (id, session, media, data, stored_at) VALUES (?, ?, ?, ?, ?)",
                id, session, media, data, storedAt);
    }

    /** 按编号取一张图,连同它属于哪个会话;没有这个编号就是空。 */
    public static Optional<Picture> picture(Reads reads, String id) {
        return reads.queryOne("SELECT session, media, data FROM stream_pictures WHERE id = ?",
                r -> new Picture(r.getString("session"), r.getString("media"), r.getBytes("data")), id);
    }

    /**
     * 删掉这位同伴所有会话里编号不在 {@code keep} 里的图;{@code keep} 里有而库里没有的编号不管。
     *
     * @return 删了几张
     */
    public static int deletePicturesExcept(Tx tx, String companion, Collection<String> keep) {
        String owned = "session IN (SELECT id FROM stream_sessions WHERE companion = ?)";
        if (keep.isEmpty()) {
            return tx.update("DELETE FROM stream_pictures WHERE " + owned, companion);
        }
        Object[] params = new Object[1 + keep.size()];
        params[0] = companion;
        int next = 1;
        for (String id : keep) {
            params[next++] = id;
        }
        return tx.update("DELETE FROM stream_pictures WHERE " + owned + " AND id NOT IN ("
                + String.join(", ", Collections.nCopies(keep.size(), "?")) + ")", params);
    }

    /** 同伴的一切:她的会话、会话里的行、会话的图、当前指针。 */
    public static void forget(Tx tx, String companion) {
        tx.update("DELETE FROM stream_pictures WHERE session IN (SELECT id FROM stream_sessions WHERE companion = ?)", companion);
        tx.update("DELETE FROM stream_rows WHERE session IN (SELECT id FROM stream_sessions WHERE companion = ?)", companion);
        tx.update("DELETE FROM stream_sessions WHERE companion = ?", companion);
        tx.update("DELETE FROM stream_current WHERE companion = ?", companion);
    }

    private static boolean exists(Reads reads, String session) {
        return reads.queryOne("SELECT id FROM stream_sessions WHERE id = ?", r -> r.getString("id"), session).isPresent();
    }

    private static Row row(Rows r) {
        return new Row(r.getLong("seq"), r.getLong("ts"), r.getString("type"), r.getString("mark"), r.getString("body"));
    }

    /** 负数在 SQLite 里意味着"不限",各引擎的说法不一样,所以一律拒绝。 */
    private static void requireLimit(int limit) {
        if (limit < 0) {
            throw new IllegalArgumentException("limit must not be negative: " + limit);
        }
    }
}
