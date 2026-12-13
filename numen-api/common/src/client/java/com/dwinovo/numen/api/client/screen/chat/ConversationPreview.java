package com.dwinovo.numen.api.client.screen.chat;

import com.dwinovo.numen.api.agent.conversation.Conversation;
import com.dwinovo.numen.api.agent.conversation.Transcript;
import com.dwinovo.numen.api.agent.llm.ConvoState;
import com.dwinovo.numen.api.client.agent.ClientCompanions;
import com.dwinovo.numen.api.client.chat.ChatDisplayModes;
import com.dwinovo.numen.api.data.ModLanguageData;
import net.minecraft.client.resources.language.I18n;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 左栏会话列表里每行的"最后一句"(Telegram 那一行淡字):谁说的、说了什么、什么时候。
 * 来源和面板正文同一份——她的记录里最后一条可见消息;所以左栏和正文永远对得上。
 *
 * <p>左栏每帧要画每一行,所以按"会话 id + 记录行数"缓存:行数没变,最后一句就没变。
 */
public final class ConversationPreview {

    /** 一行:显示文本,和它的时间戳。 */
    public record Line(String text, long ts) {}

    /** {@code lastSaid} = 她最后一句可见的话的时间戳,没有是 0;和看过的时刻比大小,不每帧重新解析。 */
    private record Cached(int lines, Line line, long lastSaid, long[] said, long wokeAt) {}

    private static final Map<String, Cached> CACHE = new HashMap<>();

    private ConversationPreview() {}

    /** 这个会话最后一句;还没说过话是 null。 */
    public static Line last(Conversation c) {
        return cached(c).line();
    }

    /** {@code since} 之后她说了几句话(左栏行右端的未读数);没有是 0。 */
    public static int unseenCount(Conversation c, long since) {
        int n = 0;
        for (long t : cached(c).said()) {
            if (t > since) n++;
        }
        return n;
    }

    /** 会话里最近一次有话递给她(主人的话、事件)的时刻,没有是 0:她这一轮活从那儿算起,左栏行右端的"干了多久"取它。 */
    public static long wokeAt(Conversation c) {
        return cached(c).wokeAt();
    }

    /** {@code since} 之后她说过话没有(本机玩家自己的话不算)。 */
    public static boolean unseen(Conversation c, long since) {
        return cached(c).lastSaid() > since;
    }

    private static Cached cached(Conversation c) {
        // 和面板正文同一个出口:它按会话要最近一页并接上实时推来的行
        List<Transcript.Entry> merged = ClientCompanions.transcript(c.id());
        int total = merged.size();
        Cached hit = CACHE.get(c.id());
        if (hit != null && hit.lines() == total) {
            return hit;
        }
        Line out = null;
        long lastSaid = 0;
        long wokeAt = 0;
        List<Long> said = new java.util.ArrayList<>();
        for (Transcript.Entry e : merged) {
            if (e.ts() <= 0) {
                continue;
            }
            if (e.msg() instanceof ConvoState.Msg.User u && !com.dwinovo.numen.api.agent.llm.Rows.isMark(u.content())) {
                wokeAt = Math.max(wokeAt, e.ts());   // 记号(分隔线、身体自己做的事)不是递给她的东西
            }
            if (e.msg() instanceof ConvoState.Msg.Assistant a
                    && !ChatDisplayModes.current().assistantText(a.turn().content()).isBlank()) {
                lastSaid = Math.max(lastSaid, e.ts());
                said.add(e.ts());
            }
        }
        for (int i = merged.size() - 1; i >= 0 && out == null; i--) {
            Transcript.Entry e = merged.get(i);
            if (e.msg() instanceof ConvoState.Msg.User u) {
                String t = flat(com.dwinovo.numen.api.agent.conversation.Quote.parse(
                        ChatDisplayModes.current().userText(u.content())).body());   // 引的那句不进预览
                if (!t.isEmpty()) {
                    out = new Line(I18n.get(ModLanguageData.Keys.RAIL_YOU) + ": " + t, e.ts());
                }
            } else if (e.msg() instanceof ConvoState.Msg.Assistant a) {
                String t = flat(ChatDisplayModes.current().assistantText(a.turn().content()));
                if (!t.isEmpty()) {
                    out = new Line(t, e.ts());
                }
            }
        }
        Cached fresh = new Cached(total, out, lastSaid, said.stream().mapToLong(Long::longValue).toArray(), wokeAt);
        CACHE.put(c.id(), fresh);
        return fresh;
    }

    /** 压成一行:换行变空格,好塞进一行淡字里。 */
    private static String flat(String s) {
        return s == null ? "" : s.replace('\n', ' ').replace('\r', ' ').strip();
    }
}
