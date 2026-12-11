package com.dwinovo.numen.api.records;

import com.dwinovo.numen.api.db.Reads;
import com.dwinovo.numen.api.db.Schema;
import com.dwinovo.numen.api.db.Step;
import com.dwinovo.numen.api.db.Tx;
import com.dwinovo.numen.api.db.Upsert;

import java.util.List;
import java.util.Optional;

/**
 * 她的记忆:一条一行,按(同伴,名字)定位。正文 {@code content} 对本类是不透明的文本。
 *
 * <p>同伴用一段不透明的文本标识(她的 UUID 的文本)。写操作都接 {@link Tx},读操作都接 {@link Reads}。
 */
public final class MemoryBook {

    /** 部件名,版本表按它记。 */
    public static final String COMPONENT = "memory";

    /** 游戏日这一列不叫 day:那是 H2 的保留字。 */
    public static final Schema SCHEMA = new Schema(COMPONENT, List.of(Step.sql(
            "CREATE TABLE IF NOT EXISTS memory_entries ("
                    + "companion VARCHAR(64) NOT NULL, name VARCHAR(255) NOT NULL, description TEXT NOT NULL, "
                    + "type VARCHAR(64) NOT NULL, game_day INTEGER NOT NULL, content TEXT NOT NULL, updated_at BIGINT NOT NULL, "
                    + "PRIMARY KEY (companion, name))")));

    /** 一条记忆,字段与笔记本里的一条一一对应;{@code day} 是游戏日。 */
    public record Memory(String name, String description, String type, int day, String content) {
    }

    /** 索引里的一条:除正文之外的全部,外加最后一次写入的时刻。 */
    public record Header(String name, String description, String type, int day, long updatedAt) {
    }

    private MemoryBook() {
    }

    /** 放进一条记忆;同名的已有就整条换掉。{@code updatedAt} 由调用方给。 */
    public static void put(Tx tx, String companion, Memory memory, long updatedAt) {
        Upsert.into("memory_entries").key("companion", companion).key("name", memory.name())
                .set("description", memory.description()).set("type", memory.type()).set("game_day", memory.day())
                .set("content", memory.content()).set("updated_at", updatedAt).apply(tx);
    }

    public static Optional<Memory> get(Reads reads, String companion, String name) {
        return reads.queryOne("SELECT name, description, type, game_day, content FROM memory_entries WHERE companion = ? AND name = ?",
                r -> new Memory(r.getString("name"), r.getString("description"), r.getString("type"), r.getInt("game_day"),
                        r.getString("content")), companion, name);
    }

    /** 她的索引:每条除正文外的字段,按名字排;不读任何正文。 */
    public static List<Header> index(Reads reads, String companion) {
        return reads.query("SELECT name, description, type, game_day, updated_at FROM memory_entries WHERE companion = ? ORDER BY name",
                r -> new Header(r.getString("name"), r.getString("description"), r.getString("type"), r.getInt("game_day"),
                        r.getLong("updated_at")), companion);
    }

    /** 她的全部记忆,带正文,按名字:导出用。平时只读索引,不读正文。 */
    public static List<Memory> all(Reads reads, String companion) {
        return reads.query("SELECT name, description, type, game_day, content FROM memory_entries WHERE companion = ? ORDER BY name",
                r -> new Memory(r.getString("name"), r.getString("description"), r.getString("type"), r.getInt("game_day"),
                        r.getString("content")), companion);
    }

    /** 删掉一条;真有这一条才返回 true。 */
    public static boolean remove(Tx tx, String companion, String name) {
        return tx.update("DELETE FROM memory_entries WHERE companion = ? AND name = ?", companion, name) > 0;
    }

    public static int count(Reads reads, String companion) {
        return reads.queryOne("SELECT COUNT(*) AS n FROM memory_entries WHERE companion = ?",
                r -> r.getInt("n"), companion).orElseThrow();
    }

    /** 同伴的全部记忆。 */
    public static void forget(Tx tx, String companion) {
        tx.update("DELETE FROM memory_entries WHERE companion = ?", companion);
    }
}
