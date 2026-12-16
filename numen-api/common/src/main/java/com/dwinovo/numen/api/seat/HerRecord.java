package com.dwinovo.numen.api.seat;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.agent.llm.Rows;
import com.dwinovo.numen.api.db.Reads;
import com.dwinovo.numen.api.db.Tx;
import com.dwinovo.numen.api.records.StreamBook;
import com.dwinovo.numen.api.records.StreamBook.NewRow;
import com.dwinovo.numen.api.records.StreamBook.Row;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * 她的对话记录在数据库里的样子({@link StreamBook}):行的内容是 {@link Rows} 的 JSON 原样存成正文,旁边的类型、时刻、标签({@link Rows#markOf})
 * 只用来查。打开一个会话只问几件事——最后一条整理边界、它指着的保留段、最后一次设定目标起的状态行——不读整个会话。
 * 每个操作接数据库给的句柄,不开事务;跨部件的事由调用方开一个事务依次调。
 *
 * <p>同伴与会话在表里是它们的 UUID 的文本。
 */
public final class HerRecord {

    /** 一次读多少行:按块往前往后读,一块读不够再读下一块。 */
    private static final int CHUNK = 500;

    private HerRecord() {}

    /** 一行在表里的样子:类型、时刻、标签取自行本身,正文是它的 JSON。写入与旧文件的导入是这同一处。 */
    public static NewRow newRow(JsonObject row) {
        return new NewRow(Rows.timeOf(row), row.get("type").getAsString(), Rows.markOf(row), row.toString());
    }

    /**
     * 打开她当前的会话,还没有会话就起一个;会话里的内容按 {@link #context} 拼。
     */
    public static ConversationOpened open(Tx tx, UUID companion, long now) {
        String who = companion.toString();
        if (StreamBook.current(tx, who).isEmpty()) {
            StreamBook.begin(tx, who, UUID.randomUUID().toString(), now);
        }
        return context(tx, companion).orElseThrow();
    }

    /**
     * 她当前会话的上下文,只读:会话里的行、最后一行、当前目标的状态行按 {@link Rows#opening} 拼;还没有会话是空。
     * 问的是:最后一条整理边界;边界起到最后的行;边界指着的保留段(从边界往前一块一块读到头尾都找到);最后一次设定目标;
     * 它之后的目标状态行。
     */
    public static Optional<ConversationOpened> context(Reads reads, UUID companion) {
        return StreamBook.current(reads, companion.toString()).map(session -> {
            Optional<Row> boundary = StreamBook.lastMarked(reads, session, Rows.MARK_BOUNDARY);
            List<JsonObject> tail = bodies(drain(reads, session, boundary.map(Row::seq).orElse(1L)));
            List<JsonObject> preserved = boundary.isEmpty() ? List.of() : preserved(reads, session, boundary.get());
            Optional<Row> set = StreamBook.lastMarked(reads, session, Rows.MARK_GOAL_SET);
            List<JsonObject> later = set.isEmpty() ? List.of()
                    : bodies(StreamBook.marked(reads, session, Rows.MARK_GOAL, set.get().seq() + 1));
            return new ConversationOpened(UUID.fromString(session), Rows.opening(tail, boundary.isPresent(), preserved,
                    Rows.goalRows(set.map(HerRecord::body).orElse(null), later)));
        });
    }

    /** 边界指着的保留段:从边界往前读,头尾都找到为止。读到会话开头也没找全(记录被人动过)是空,并说一声。 */
    private static List<JsonObject> preserved(Reads reads, String session, Row boundary) {
        Rows.Segment segment = Rows.segmentOf(body(boundary));
        if (segment == null) {
            return List.of();
        }
        List<Row> older = new ArrayList<>();
        long before = boundary.seq();
        while (true) {
            List<Row> chunk = StreamBook.before(reads, session, before, CHUNK);
            older.addAll(0, chunk);
            List<JsonObject> found = Rows.preserved(bodies(older), segment);
            if (found != null) {
                return found;
            }
            if (chunk.size() < CHUNK) {
                Constants.LOG.warn("[numen-convo] the kept segment {}..{} of the compaction in {} is not in the record",
                        segment.head(), segment.tail(), session);
                return List.of();
            }
            before = chunk.get(0).seq();
        }
    }

    /**
     * 往她当前的会话后面追加这些行。{@code session} 不是她此刻在写的那一份(别的连接开了新会话之后)什么也不写,返回 false。
     *
     * @return 写了
     */
    public static boolean append(Tx tx, UUID companion, UUID session, List<JsonObject> rows) {
        if (!StreamBook.current(tx, companion.toString()).map(session.toString()::equals).orElse(false)) {
            return false;
        }
        StreamBook.append(tx, session.toString(), rows.stream().map(HerRecord::newRow).toList());
        return true;
    }

    /** 她接着在一份新的会话里写(清空上下文);旧的一份留在原处。会话 id 已有是 {@link IllegalArgumentException}。 */
    public static void begin(Tx tx, UUID companion, UUID session, long now) {
        StreamBook.begin(tx, companion.toString(), session.toString(), now);
    }

    /**
     * 存一张图进她此刻在写的会话。
     *
     * @throws IllegalArgumentException 她没有当前会话;或这个编号已经有了
     */
    public static void putPicture(Tx tx, UUID companion, String id, String media, byte[] data, long now) {
        String session = StreamBook.current(tx, companion.toString()).orElseThrow(() ->
                new IllegalArgumentException("Companion " + companion + " has no current session"));
        StreamBook.putPicture(tx, session, id, media, data, now);
    }

    /** 删掉她所有会话里编号不在 {@code keep} 里的图。 */
    public static void deletePicturesExcept(Tx tx, UUID companion, Collection<String> keep) {
        StreamBook.deletePicturesExcept(tx, companion.toString(), keep);
    }

    /** 按编号取她的一张图;不是她的某个会话里的图(或没有这个编号)是空。 */
    public static Optional<StreamBook.Picture> picture(Reads reads, UUID companion, String id) {
        return StreamBook.picture(reads, id).filter(picture -> StreamBook.sessions(reads, companion.toString()).stream()
                .anyMatch(session -> session.id().equals(picture.session())));
    }

    /** 她此刻在写的会话;还没有过是空。 */
    public static Optional<UUID> current(Reads reads, UUID companion) {
        return StreamBook.current(reads, companion.toString()).map(UUID::fromString);
    }

    /** 当前会话的原文:一行一条 JSON;没有会话是空串。 */
    public static String text(Reads reads, UUID companion) {
        StringBuilder text = new StringBuilder();
        for (String session : StreamBook.current(reads, companion.toString()).stream().toList()) {
            drain(reads, session, 1).forEach(row -> text.append(row.body()).append('\n'));
        }
        return text.toString();
    }

    /** 会话里从 {@code fromSeq} 起到最后的全部行,一块一块读。 */
    static List<Row> drain(Reads reads, String session, long fromSeq) {
        List<Row> all = new ArrayList<>();
        long next = fromSeq;
        while (true) {
            List<Row> chunk = StreamBook.from(reads, session, next, CHUNK);
            all.addAll(chunk);
            if (chunk.size() < CHUNK) {
                return all;
            }
            next = chunk.get(chunk.size() - 1).seq() + 1;
        }
    }

    static JsonObject body(Row row) {
        return JsonParser.parseString(row.body()).getAsJsonObject();
    }

    static List<JsonObject> bodies(List<Row> rows) {
        return rows.stream().map(HerRecord::body).toList();
    }
}
