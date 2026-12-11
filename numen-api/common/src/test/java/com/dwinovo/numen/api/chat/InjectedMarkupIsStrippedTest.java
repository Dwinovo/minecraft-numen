package com.dwinovo.numen.api.chat;

import com.dwinovo.numen.api.client.chat.OwnerWordsMode;
import com.dwinovo.numen.api.agent.inbox.EventQueue;
import com.dwinovo.numen.api.agent.inbox.EventTypes;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 面板上"主人说的话"只是 {@code <query>} 标记里的那些:队列倒出来的别的东西(事件、附带的正文、插在前头的提示、
 * 联系人说的话)一个字都不漏到面板上。
 *
 * <p>这里不手写样本,<b>直接拿队列真实倒出来的东西喂给过滤器</b>。
 */
class InjectedMarkupIsStrippedTest {

    /** 往队列里放一条:像服务端那样给它盖上下一个编号。 */
    private static boolean push(EventQueue q, String type, String text, long now, boolean urgent) {
        long next = q.entries().stream().mapToLong(EventQueue.Entry::seq).max().orElse(0L) + 1;
        return q.accept(new EventQueue.Entry(type, text, now, urgent, null, next, null));
    }

    private static final long T0 = 1_700_000_000_000L;

    private static String render(EventQueue q) {
        return String.join("\n", EventQueue.render(q.takeEntries()));
    }

    /** 挂在 {@code <query>} 外面的东西(技能正文等,见 {@code EventQueue#said}):模型看得到,面板只画标记里的话。 */
    @Test
    void whatIsAttachedAfterAQueryStaysOutOfTheChatFlow() {
        EventQueue q = new EventQueue();
        push(q, EventTypes.QUERY, "<query>去挖铁</query>\n<skill>挖矿的做法</skill>", T0, true);

        assertEquals("去挖铁", new OwnerWordsMode().userText(render(q)), "附带的正文不是主人说的话");
    }

    /** 主人的话带着说话时的游戏日期钟点属性,面板画出来的仍只是他的原话。 */
    @Test
    void theStampOnAQueryIsNotPartOfWhatTheOwnerSaid() {
        EventQueue q = new EventQueue();
        push(q, EventTypes.QUERY, EventQueue.query("去挖铁", 3 * 24000L + 15250L, "player@000001 (Owner)"), T0, true);

        assertEquals("去挖铁", new OwnerWordsMode().userText(render(q)));
    }

    @Test
    void aPureEventBatchShowsNothingToTheOwner() {
        // 全是世界发生的事,主人一个字都没说 —— 面板上不该出现任何东西
        EventQueue q = new EventQueue();
        push(q, EventTypes.DEATH, "<event kind=\"death\" day=\"0\" t=\"06:43\">你刚才死了</event>", T0, true);
        push(q, EventTypes.REFLEX, "<event kind=\"reflex\" day=\"0\" t=\"06:44\" reflex=\"mlg\">broke a fall with a water bucket</event>", T0, false);

        String shown = new OwnerWordsMode().userText(render(q));

        assertTrue(shown.isEmpty(), "面板上漏出了协议记号:" + shown);
    }

    @Test
    void ownerWordsSurviveEventsAroundThem() {
        EventQueue q = new EventQueue();
        push(q, EventTypes.REFLEX, "<event kind=\"reflex\" day=\"0\" t=\"06:44\" reflex=\"mlg\">broke a fall with a water bucket</event>", T0, false);
        push(q, EventTypes.QUERY, "<query>你在干嘛</query>", T0, true);

        assertEquals("你在干嘛", new OwnerWordsMode().userText(render(q)));
    }

    @Test
    void noStrayAngleBracketsSurviveAnything() {
        // 兜底:不论队列里装的是什么组合,剥完都不该剩下尖括号
        EventQueue q = new EventQueue();
        push(q, EventTypes.TASK_FINISHED, "<event kind=\"task_finished\" id=\"t1\">挖完了</event>", T0, false);
        push(q, EventTypes.DIMENSION_CHANGE, "<event kind=\"dimension_change\"/>", T0, false);
        push(q, EventTypes.QUERY, "<query>好</query>", T0, true);

        String shown = new OwnerWordsMode().userText(render(q));

        assertEquals("好", shown);
        assertTrue(shown.indexOf('<') < 0 && shown.indexOf('>') < 0, shown);
    }

    /** 插在一条消息前头的提示、联系人说的那一块,都是系统添给她读的,不是主人说的。 */
    @Test
    void whatTheSystemPutsAroundAMessageIsNotTheOwnerSpeaking() {
        String message = "1 contact has unread messages; ListContacts shows which.\n"
                + "<chat id=\"player@c4c4c4\" name=\"Momo\">\n[player@c4c4c4 (Momo), a companion] hi\n</chat>\n"
                + com.dwinovo.numen.api.contact.ChatBlock.FOOTER;

        assertEquals("", new OwnerWordsMode().userText(message));
        assertEquals("好", new OwnerWordsMode().userText(message + "\n<query>好</query>"));
    }

    @Test
    void anEmptyQueueRendersToNothing() {
        assertEquals(List.of(), EventQueue.render(new EventQueue().takeEntries()));
    }
}
