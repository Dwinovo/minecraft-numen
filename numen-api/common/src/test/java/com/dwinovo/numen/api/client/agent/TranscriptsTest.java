package com.dwinovo.numen.api.client.agent;

import com.dwinovo.numen.api.agent.conversation.Transcript;
import com.dwinovo.numen.api.agent.llm.Rows;
import com.dwinovo.numen.api.agent.llm.ConvoState;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 面板看的会话记录:翻页取回的老行加上实时推来的新行,一行不重不漏。 */
class TranscriptsTest {

    private static final UUID A = UUID.randomUUID();
    /** 会话的 id 就是她的 UUID 的文本。 */
    private static final String G = A.toString();

    private final Transcripts transcripts = new Transcripts();

    private static Transcript.Entry entry(UUID who, String id, long ts, ConvoState.Msg msg) {
        return new Transcript.Entry(ts, who, msg, id, List.of());
    }

    private static Rows.Line line(String id, long ts, ConvoState.Msg msg) {
        return new Rows.Line(id, ts, msg, List.of());
    }

    /** 她此刻在她的第一份会话里。 */
    private static final UUID NOW = UUID.fromString("00000000-0000-0000-0000-0000000000a1");

    @Test
    void theFirstPageIsAskedForOnceAndOlderOnesOnlyWhileThereAreMore() {
        assertTrue(transcripts.wantsFirstPage(G));
        transcripts.asked(G);
        assertFalse(transcripts.wantsFirstPage(G), "已经在要了");

        transcripts.page(G, List.of(entry(A, "a2", 2000, new ConvoState.Msg.User("<query>二</query>"))), "c1", true, NOW);
        assertTrue(transcripts.wantsOlder(G));
        transcripts.asked(G);
        assertFalse(transcripts.wantsOlder(G), "更早的一页也不重复要");

        transcripts.page(G, List.of(entry(A, "a1", 1000, new ConvoState.Msg.User("<query>一</query>"))), "c0", false, NOW);
        assertFalse(transcripts.wantsOlder(G), "没有更早的了");
        assertEquals(List.of("a1", "a2"), transcripts.entries(G).stream().map(e -> e.id()).toList(),
                "老的接在前面");
    }

    @Test
    void aLineThatArrivesLiveIsAppendedOnlyOnceTheConversationIsLoaded() {
        transcripts.live(A, NOW, List.of(line("a3", 3000, new ConvoState.Msg.User("<query>三</query>"))));
        assertTrue(transcripts.entries(G).isEmpty(), "还没取过最新一页:那一页回来会带上它");

        transcripts.page(G, List.of(entry(A, "a2", 2000, new ConvoState.Msg.User("<query>二</query>"))), "c", false, NOW);
        transcripts.live(A, NOW, List.of(line("a3", 3000, new ConvoState.Msg.User("<query>三</query>"))));
        transcripts.live(A, NOW, List.of(line("a3", 3000, new ConvoState.Msg.User("<query>三</query>"))));

        assertEquals(2, transcripts.entries(G).size(), "同一行编号只收一次");
    }

    @Test
    void aPageDoesNotRepeatWhatAlreadyCameLive() {
        transcripts.page(G, List.of(entry(A, "a2", 2000, new ConvoState.Msg.User("<query>二</query>"))), "c", true, NOW);
        transcripts.live(A, NOW, List.of(line("a3", 3000, new ConvoState.Msg.User("<query>三</query>"))));

        transcripts.page(G, List.of(entry(A, "a1", 1000, new ConvoState.Msg.User("<query>一</query>")),
                entry(A, "a2", 2000, new ConvoState.Msg.User("<query>二</query>"))), "c0", false, NOW);

        assertEquals(List.of("a1", "a2", "a3"), transcripts.entries(G).stream().map(e -> e.id()).toList());
    }
}
