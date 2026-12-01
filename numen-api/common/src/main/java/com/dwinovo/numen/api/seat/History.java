package com.dwinovo.numen.api.seat;

import com.dwinovo.numen.api.agent.conversation.Transcript;
import com.dwinovo.numen.api.agent.llm.Rows;
import com.dwinovo.numen.api.db.Reads;
import com.dwinovo.numen.api.records.StreamBook;
import com.dwinovo.numen.api.records.StreamBook.Row;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 她的对话记录,按页往前翻,在服务端读。"她的记录里发生了什么"是一个读取问题,只在这一处答,她的主人读它:面板、外部大脑都从这里取。
 *
 * <p>翻页的游标是不透明串(翻到了哪一行的编号),客户端原样带回来;空是最新一页。
 * 读排在数据库的车道上,在它前面交的追加都落下去之后才读,所以刚说的话一定在页里。
 */
public final class History {

    /** 一页的行数。 */
    public static final int PAGE = 60;
    /** 一次往前读多少行。 */
    private static final int CHUNK = 500;

    /**
     * 一页。
     *
     * @param entries 按时间从老到新
     * @param cursor  再往前翻带回来的游标
     * @param more    再往前还有没有这个会话的行
     * @param conversation 她此刻在写哪一份会话:客户端据此认出她换了新的会话(清空上下文),把旧的时间线作废;她还没有会话是 {@code null}
     */
    public record Page(List<Transcript.Entry> entries, String cursor, boolean more, UUID conversation) {

        public JsonObject toJson() {
            JsonArray list = new JsonArray();
            for (Transcript.Entry entry : entries) {
                JsonObject o = new JsonObject();
                o.addProperty("ts", entry.ts());
                o.addProperty("companion", entry.companion().toString());
                o.addProperty("id", entry.id());
                JsonArray rows = new JsonArray();
                entry.rows().forEach(rows::add);
                o.add("rows", rows);
                list.add(o);
            }
            JsonObject o = new JsonObject();
            o.add("entries", list);
            o.addProperty("cursor", cursor);
            o.addProperty("more", more);
            if (conversation != null) {
                o.addProperty("conversation", conversation.toString());
            }
            return o;
        }

        public static Page fromJson(JsonObject o) {
            List<Transcript.Entry> entries = new ArrayList<>();
            for (JsonElement e : o.getAsJsonArray("entries")) {
                JsonObject entry = e.getAsJsonObject();
                List<JsonObject> rows = new ArrayList<>();
                entry.getAsJsonArray("rows").forEach(r -> rows.add(r.getAsJsonObject()));
                // 一条的行读出来是一条消息:翻页时服务端只会把整条消息的行放在一起
                entries.add(new Transcript.Entry(entry.get("ts").getAsLong(), UUID.fromString(entry.get("companion").getAsString()),
                        Rows.lines(rows).getFirst().msg(), entry.get("id").getAsString(), rows));
            }
            UUID now = o.has("conversation") ? UUID.fromString(o.get("conversation").getAsString()) : null;
            return new Page(List.copyOf(entries), o.get("cursor").getAsString(), o.get("more").getAsBoolean(), now);
        }
    }

    private History() {}

    /**
     * 取一页:她当前的会话里,从游标往前最新的 {@code limit} 条消息。往前一块一块读行,读到凑够一页、或读到会话开头;游标记读到哪一行的编号。
     * 她还没有会话是空的一页。
     */
    public static Page page(Reads reads, UUID companion, String cursor, int limit) {
        UUID session = HerRecord.current(reads, companion).orElse(null);
        if (session == null) {
            return new Page(List.of(), "", false, null);
        }
        Older read = older(reads, session.toString(), readCursor(cursor), limit + 1);
        List<Rows.Line> chosen = read.lines().subList(Math.max(0, read.lines().size() - limit), read.lines().size());
        List<Transcript.Entry> entries = new ArrayList<>();
        for (Rows.Line line : chosen) {
            entries.add(new Transcript.Entry(line.ts(), companion, line.msg(), line.id(), line.rows()));
        }
        // 游标走到这一页里最老的那一行:比它新的都在这一页里了;这一页空,游标不动
        Long next = chosen.isEmpty() ? readCursor(cursor) : read.seqs().get(chosen.getFirst().id());
        boolean more = read.lines().stream().anyMatch(line -> next == null || read.seqs().get(line.id()) < next);
        return new Page(List.copyOf(entries), next == null ? "" : next.toString(), more, session);
    }

    /** 读出来的几行,与每行(按它的 id)第一行的行编号。 */
    private record Older(List<Rows.Line> lines, Map<String, Long> seqs) {}

    /**
     * 一个会话里 {@code beforeSeq} 那一行之前(null 是从最新起)的最新 {@code want} 条消息,从老到新。
     * 往前一块一块读行,读到的行第一条可能是被块的边缘截断的一条消息,所以不算,等下一块补全;读到会话开头才算。
     */
    private static Older older(Reads reads, String session, Long beforeSeq, int want) {
        List<Row> rows = new ArrayList<>();
        long before = beforeSeq == null ? Long.MAX_VALUE : beforeSeq;
        boolean whole = false;
        List<Rows.Line> lines = List.of();
        Map<String, Long> seqs = new HashMap<>();
        while (!whole) {
            List<Row> chunk = StreamBook.before(reads, session, before, CHUNK);
            whole = chunk.size() < CHUNK;
            rows.addAll(0, chunk);
            if (!chunk.isEmpty()) {
                before = chunk.getFirst().seq();
            }
            Map<String, Long> byUuid = new HashMap<>();
            rows.forEach(row -> byUuid.putIfAbsent(Rows.uuidOf(HerRecord.body(row)), row.seq()));
            List<Rows.Line> all = Rows.lines(HerRecord.bodies(rows));
            lines = whole || all.isEmpty() ? all : all.subList(1, all.size());
            seqs = byUuid;
            if (lines.size() >= want) {
                break;
            }
        }
        List<Rows.Line> newest = lines.subList(Math.max(0, lines.size() - want), lines.size());
        Map<String, Long> known = seqs;
        Map<String, Long> firstSeq = new HashMap<>();
        newest.forEach(line -> firstSeq.put(line.id(), known.get(line.id())));
        return new Older(newest, firstSeq);
    }

    // ---- 游标 ----

    /** 游标是翻到的那一行的编号;读不懂(客户端的状态坏了)就从最新一页重来,不替它猜。 */
    private static Long readCursor(String cursor) {
        if (cursor == null || cursor.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(cursor);
        } catch (NumberFormatException unreadable) {
            return null;
        }
    }
}
