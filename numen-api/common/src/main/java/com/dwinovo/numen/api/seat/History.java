package com.dwinovo.numen.api.seat;

import com.dwinovo.numen.api.agent.conversation.Transcript;
import com.dwinovo.numen.api.agent.llm.Rows;
import com.dwinovo.numen.api.db.Reads;
import com.dwinovo.numen.api.records.StreamBook;
import com.dwinovo.numen.api.records.StreamBook.Row;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * 一个会话的记录,按页往前翻,在服务端读。"这个会话发生了什么"是一个读取问题,只在这一处答:成员各自的对话记录里盖着这个会话印的行,
 * 按时间归并({@link Transcript}),主人的一句话在每个醒着的成员那儿各有一份副本,归并成一行。面板、外部大脑都从这里读;单聊是成员
 * 只有她一个、没有会话印的会话。
 *
 * <p>翻页的游标是不透明串(各成员各自翻到了哪一行的编号),客户端原样带回来;空是最新一页。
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
     * @param conversations 成员各自此刻在写哪一份会话:客户端据此认出她换了新的会话(清空上下文),把旧的时间线作废
     */
    public record Page(List<Transcript.Entry> entries, String cursor, boolean more, Map<UUID, UUID> conversations) {

        public JsonObject toJson() {
            JsonArray list = new JsonArray();
            for (Transcript.Entry entry : entries) {
                JsonObject o = new JsonObject();
                o.addProperty("ts", entry.ts());
                o.addProperty("companion", entry.companion().toString());
                JsonObject ids = new JsonObject();
                entry.ids().forEach((member, id) -> ids.addProperty(member.toString(), id));
                o.add("ids", ids);
                JsonArray rows = new JsonArray();
                entry.rows().forEach(rows::add);
                o.add("rows", rows);
                list.add(o);
            }
            JsonObject o = new JsonObject();
            o.add("entries", list);
            o.addProperty("cursor", cursor);
            o.addProperty("more", more);
            JsonObject now = new JsonObject();
            conversations.forEach((member, conversation) -> now.addProperty(member.toString(), conversation.toString()));
            o.add("conversations", now);
            return o;
        }

        public static Page fromJson(JsonObject o) {
            List<Transcript.Entry> entries = new ArrayList<>();
            for (JsonElement e : o.getAsJsonArray("entries")) {
                JsonObject entry = e.getAsJsonObject();
                List<JsonObject> rows = new ArrayList<>();
                entry.getAsJsonArray("rows").forEach(r -> rows.add(r.getAsJsonObject()));
                Map<UUID, String> ids = new HashMap<>();
                entry.getAsJsonObject("ids").asMap().forEach((member, id) -> ids.put(UUID.fromString(member), id.getAsString()));
                // 一条的行读出来是一条消息:翻页时服务端只会把整条消息的行放在一起
                entries.add(new Transcript.Entry(entry.get("ts").getAsLong(), UUID.fromString(entry.get("companion").getAsString()),
                        Rows.lines(rows).getFirst().msg(), ids, rows));
            }
            Map<UUID, UUID> now = new LinkedHashMap<>();
            o.getAsJsonObject("conversations").asMap().forEach((member, conversation) ->
                    now.put(UUID.fromString(member), UUID.fromString(conversation.getAsString())));
            return new Page(List.copyOf(entries), o.get("cursor").getAsString(), o.get("more").getAsBoolean(), now);
        }
    }

    private History() {}

    /**
     * 取一页:这个会话的成员各读一段,归并,留最新的 {@code limit} 行。每一行说清是谁那份记录里的、各份记录里的行编号。
     * 每个成员从她当前的会话末尾往前一块一块读行,按 {@code conv} 在这里挑出这个会话印的行(会话印不是存储里的标签),
     * 读到凑够一页、或读到会话开头;游标记各成员读到哪一行的编号。
     *
     * @param members 成员与她们此刻的会话,按成员表的顺序
     * @param tag     会话印;{@code null} = 就她一个的单聊
     */
    public static Page page(Reads reads, Map<UUID, UUID> members, String tag, String cursor, int limit) {
        Map<UUID, Long> from = readCursor(cursor);
        Map<UUID, List<Rows.Line>> older = new LinkedHashMap<>();
        Map<UUID, Map<String, Long>> seqOf = new HashMap<>();
        members.forEach((member, session) -> {
            Older read = older(reads, session.toString(), tag, from.get(member), limit + 1);
            older.put(member, read.lines());
            seqOf.put(member, read.seqs());
        });
        List<Transcript.Entry> merged = Transcript.merge(tag, older);
        List<Transcript.Entry> chosen = merged.subList(Math.max(0, merged.size() - limit), merged.size());
        // 游标走到这一页里每份记录最老的那一行:比它新的都在这一页里了;这一页里没有她的成员,游标不动
        Map<UUID, Long> next = new HashMap<>(from);
        Map<UUID, Long> oldest = new HashMap<>();
        for (Transcript.Entry entry : chosen) {
            entry.ids().forEach((member, id) -> oldest.putIfAbsent(member, seqOf.get(member).get(id)));
        }
        next.putAll(oldest);
        boolean more = older.entrySet().stream().anyMatch(e -> e.getValue().stream().anyMatch(
                line -> next.get(e.getKey()) == null || seqOf.get(e.getKey()).get(line.id()) < next.get(e.getKey())));
        return new Page(List.copyOf(chosen), writeCursor(next), more, members);
    }

    /** 一个成员读出来的几行,与每行(按它的 id)第一行的行编号。 */
    private record Older(List<Rows.Line> lines, Map<String, Long> seqs) {}

    /**
     * 一个会话里 {@code beforeSeq} 那一行之前(null 是从最新起)、{@code conv} 是 {@code tag} 的最新 {@code want} 条消息,从老到新。
     * 往前一块一块读行,读到的行第一条可能是被块的边缘截断的一条消息,所以不算,等下一块补全;读到会话开头才算。
     */
    private static Older older(Reads reads, String session, String tag, Long beforeSeq, int want) {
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
            List<Rows.Line> complete = whole || all.isEmpty() ? all : all.subList(1, all.size());
            lines = complete.stream().filter(line -> Objects.equals(line.conv(), tag)).toList();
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

    private static Map<UUID, Long> readCursor(String cursor) {
        Map<UUID, Long> out = new HashMap<>();
        if (cursor == null || cursor.isBlank()) {
            return out;
        }
        try {
            for (Map.Entry<String, JsonElement> e : JsonParser.parseString(cursor).getAsJsonObject().entrySet()) {
                out.put(UUID.fromString(e.getKey()), e.getValue().getAsLong());
            }
        } catch (RuntimeException unreadable) {
            out.clear();   // 读不懂的游标从最新一页重来:客户端的状态坏了,不该替它猜
        }
        return out;
    }

    private static String writeCursor(Map<UUID, Long> cursor) {
        JsonObject o = new JsonObject();
        cursor.forEach((member, seq) -> o.addProperty(member.toString(), seq));
        return o.toString();
    }
}
