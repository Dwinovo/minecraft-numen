package com.dwinovo.numen.api.client.agent;

import com.dwinovo.numen.api.agent.conversation.Transcript;
import com.dwinovo.numen.api.agent.llm.Rows;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 面板正在看的会话记录,从服务端来的:翻页取回的老行加上之后实时推来的新行,按会话各一条时间线(会话的 id 就是她的 UUID)。
 * 内存里的视图,不落盘、不是任何东西的副本——真源是服务端的对话记录,关了面板就丢,再开重新取最新一页。
 * 主人自己的面板也走这一条,不从本机的大脑另取一份。她换了新的会话(清空上下文)之后,所有时间线作废,面板再取。
 *
 * <p>线程:客户端主线程。
 */
public final class Transcripts {

    /** 一个会话的时间线,和再往前翻的状态。 */
    private static final class Line {
        final List<Transcript.Entry> entries = new ArrayList<>();
        final Set<String> ids = new HashSet<>();
        String cursor = "";
        boolean more = true;
        boolean loaded;
        boolean loading;
    }

    private final Map<String, Line> lines = new HashMap<>();
    /** 她们此刻各在写哪一份会话:服务端说的最后一次。 */
    private final Map<UUID, UUID> conversations = new HashMap<>();

    private Line of(String conversation) {
        return lines.computeIfAbsent(conversation, id -> new Line());
    }

    /** 这个会话已读到手的记录,从老到新。 */
    public List<Transcript.Entry> entries(String conversation) {
        Line line = lines.get(conversation);
        return line == null ? List.of() : List.copyOf(line.entries);
    }

    /** 最新一页还没取过,也没在取:该去要了。 */
    public boolean wantsFirstPage(String conversation) {
        Line line = of(conversation);
        return !line.loaded && !line.loading;
    }

    /** 再往前还有、而且没在取:往上翻到头时该去要了。 */
    public boolean wantsOlder(String conversation) {
        Line line = of(conversation);
        return line.loaded && line.more && !line.loading;
    }

    /** 要下一页的游标;最新一页是空串。 */
    public String cursor(String conversation) {
        return of(conversation).cursor;
    }

    /** 请求发出去了。 */
    public void asked(String conversation) {
        of(conversation).loading = true;
    }

    /** 一页回来了:老行接在时间线前面(已有的行编号不重复),游标与"还有没有"换成这页带回来的。 */
    public void page(String conversation, List<Transcript.Entry> older, String cursor, boolean more,
                     UUID inConversation) {
        if (inConversation != null) {
            conversations.put(UUID.fromString(conversation), inConversation);
        }
        Line line = of(conversation);
        List<Transcript.Entry> fresh = new ArrayList<>();
        for (Transcript.Entry entry : older) {
            if (line.ids.add(entry.id())) {
                fresh.add(entry);
            }
        }
        line.entries.addAll(0, fresh);
        line.cursor = cursor;
        line.more = more;
        line.loaded = true;
        line.loading = false;
    }

    /**
     * 实时推来的几行。没打开过的会话不收;打开了还在取最新一页的收下(那一页回来时按行编号去重)。
     * 她换了新的会话(推来的会话 id 与记着的不同)就把所有时间线作废,面板重新取。
     *
     * @param conversation 她此刻在写的会话
     */
    public void live(UUID companion, UUID conversation, List<Rows.Line> rows) {
        UUID known = conversations.put(companion, conversation);
        if (known != null && !known.equals(conversation)) {
            lines.clear();
            return;
        }
        for (Rows.Line row : rows) {
            Line line = lines.get(companion.toString());
            if (line == null || row.id() != null && line.ids.contains(row.id())) {
                continue;
            }
            line.ids.add(row.id());
            line.entries.add(new Transcript.Entry(row.ts(), companion, row.msg(), row.id(), row.rows()));
        }
    }

    /** 这个会话的记录不要了(关了面板、离开会话)。 */
    public void forget(String conversation) {
        lines.remove(conversation);
    }

    /** 全部不要了(断线)。 */
    public void clear() {
        lines.clear();
        conversations.clear();
    }
}
