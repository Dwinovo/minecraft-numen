package com.dwinovo.numen.api.client.screen.chat;

import com.dwinovo.numen.api.agent.conversation.Conversation;
import com.dwinovo.numen.api.agent.conversation.Transcript;
import com.dwinovo.numen.api.agent.llm.ConvoState;
import com.dwinovo.numen.api.client.agent.ClientCompanions;
import com.dwinovo.numen.api.client.agent.Conversations;
import com.dwinovo.numen.api.client.agent.NumenRoster;
import com.dwinovo.numen.api.client.chat.ChatDisplayModes;
import com.dwinovo.numen.api.data.ModLanguageData;
import net.minecraft.client.resources.language.I18n;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 左栏会话列表里每行的"最后一句"(Telegram 那一行淡字):谁说的、说了什么、什么时候。
 * 来源和面板正文同一份——成员日志按会话印归并后的最后一条可见消息;所以左栏和正文永远对得上。
 *
 * <p>归并要排序,左栏每帧要画每一行,所以按"会话 id + 各成员日志行数"缓存:行数没变,最后一句就没变。
 */
public final class ConversationPreview {

    /** 一行:显示文本(多人会话里带说话人),和它的时间戳。 */
    public record Line(String text, long ts) {}

    /** {@code lastSaid} = 别人(她们、她的另一位主人)最后一句可见的话的时间戳,没有是 0;和看过的时刻比大小,不每帧重新解析。 */
    private record Cached(int lines, Line line, long lastSaid, long[] said, long wokeAt) {}

    private static final Map<String, Cached> CACHE = new HashMap<>();

    private ConversationPreview() {}

    /** 这个会话最后一句;还没说过话是 null。 */
    public static Line last(Conversation c) {
        return cached(c).line();
    }

    /** {@code since} 之后别人说了几句话(左栏行右端的未读数);没有是 0。 */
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

    /** {@code since} 之后别人说过话没有——她们,和她的另一位主人(本机玩家自己的话不算)。 */
    public static boolean unseen(Conversation c, long since) {
        return cached(c).lastSaid() > since;
    }

    private static Cached cached(Conversation c) {
        Conversations convos = Conversations.instance();
        // 和面板正文同一个出口:它按会话要最近一页并接上实时推来的行
        List<Transcript.Entry> merged = ClientCompanions.transcript(c.id());
        int total = merged.size();
        Cached hit = CACHE.get(c.id());
        if (hit != null && hit.lines() == total) {
            return hit;
        }
        UUID her = convos.soloOf(c);
        UUID me = ClientCompanions.viewer();
        // 说话的不止她和我:群,或者她不止一位主人——最后一句得标是谁说的
        boolean group = her == null || NumenRoster.instance().severalKeepers(her);
        Line out = null;
        long lastSaid = 0;
        long wokeAt = 0;
        List<Long> said = new java.util.ArrayList<>();
        for (Transcript.Entry e : merged) {
            if (e.ts() <= 0) {
                continue;
            }
            if (e.msg() instanceof ConvoState.Msg.User) {
                wokeAt = Math.max(wokeAt, e.ts());
            }
            if (e.msg() instanceof ConvoState.Msg.Assistant a
                    && !ChatDisplayModes.current().assistantText(a.turn().content()).isBlank()) {
                lastSaid = Math.max(lastSaid, e.ts());
                said.add(e.ts());
            } else if (e.msg() instanceof ConvoState.Msg.User u
                    && NumenRoster.instance().otherSpeaker(e.companion(), u.from(), me) != null
                    && !ChatDisplayModes.current().userText(u.content()).isBlank()) {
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
                    var other = NumenRoster.instance().otherSpeaker(e.companion(), u.from(), me);
                    out = new Line((other == null ? I18n.get(ModLanguageData.Keys.RAIL_YOU) : other.shown()) + ": " + t,
                            e.ts());
                }
            } else if (e.msg() instanceof ConvoState.Msg.Assistant a) {
                String t = flat(ChatDisplayModes.current().assistantText(a.turn().content()));
                if (!t.isEmpty()) {
                    // 群里标谁说的;就他俩不标——只可能是她
                    String who = group ? NumenRoster.instance().name(e.companion()) : null;
                    out = new Line(who == null ? t : who + ": " + t, e.ts());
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
