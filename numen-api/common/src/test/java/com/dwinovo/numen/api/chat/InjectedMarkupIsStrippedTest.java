package com.dwinovo.numen.api.chat;

import com.dwinovo.numen.api.client.chat.OwnerWordsMode;
import com.dwinovo.numen.api.agent.inbox.EventQueue;
import com.dwinovo.numen.api.agent.inbox.EventTypes;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 队列<b>发</b>什么记号,面板就得<b>剥</b>掉什么记号。
 *
 * <h2>为什么把这两边绑在一条测试里</h2>
 * 它们住在两个模块、各写各的:{@link EventQueue#render} 拼协议记号,
 * {@link OwnerWordsMode} 用一串正则把记号剥掉只留主人的原话。
 * 加一个新标签只改一边,另一边不会报错——只会在面板上漏出半截尖括号。
 *
 * <p>真发生过:给事件加了 {@code <events>} 分组包装,而剥的那条规则是
 * {@code <event\b}——"events" 在 t 与 s 之间没有词边界,整个包装漏掉了,
 * 主人看到的是字面的 {@code <events></events>} 两行,还以为模组在发空事件。
 *
 * <p>所以这里不手写样本,<b>直接拿队列真实倒出来的东西喂给过滤器</b>。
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

    /** 场合挂在 {@code <query>} 外面(见 {@code CompanionLoop.Rooms#audienceLine}):模型看得到,面板只画标记里的话。 */
    @Test
    void theAudienceAfterAQueryStaysOutOfTheChatFlow() {
        EventQueue q = new EventQueue();
        push(q, EventTypes.QUERY, "<query>去挖铁</query>\n<audience turn=\"17\">阿岚、小梅</audience>", T0, true);

        assertEquals("去挖铁", new OwnerWordsMode().userText(render(q)), "谁在听不是主人说的话");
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

    @Test
    void anEmptyQueueRendersToNothing() {
        assertEquals(List.of(), EventQueue.render(new EventQueue().takeEntries()));
    }
}
