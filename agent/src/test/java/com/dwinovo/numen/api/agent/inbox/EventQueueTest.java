package com.dwinovo.numen.api.agent.inbox;

import com.dwinovo.numen.api.agent.llm.PictureRef;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 输入队列的全部规则。
 *
 * <p>这层决定的是主人对这个模组的第一印象:开口太勤是聒噪,该说的时候不说是死气沉沉,
 * 而两者都会被当成 BUG。规则只有一条——<b>急件、攒够条数、攒够时长,锁着就等</b>——
 * 所以这套测试的重点是<b>它真的没有第四条</b>:不看谁发的、不看她在干嘛;急不急在入队那一刻
 * 由类型表和发送方定下,之后只认条目上的标记。
 */
class EventQueueTest {

    private static final long T0 = 1_000_000L;

    private static EventQueue fresh() {
        return new EventQueue();
    }

    private static EventQueue withEvents(int n, long now) {
        EventQueue q = fresh();
        for (int i = 0; i < n; i++) {
            Queues.push(q, EventTypes.TASK_FINISHED, "<event>第" + i + "件</event>", now, false);
        }
        return q;
    }

    @Test
    void aQueuedMessageCarriesItsPictureReferencesThroughJson() {
        EventQueue.Entry entry = EventQueue.said("看", T0, "player@ab12cd", null, T0,
                List.of(new PictureRef("p1", "image/png")));

        EventQueue.Entry back = EventQueue.Entry.fromJson(entry.toJson());

        assertEquals(List.of(new PictureRef("p1", "image/png")), back.pictures());
        assertEquals(entry.text(), back.text());
    }

    @Test
    void theChatPreviewOfAQueuedMessageCarriesItsPictures() {
        EventQueue q = fresh();
        q.accept(EventQueue.said("看", T0, "player@ab12cd", null, T0,
                List.of(new PictureRef("p1", "image/png"))));

        assertEquals(List.of(new PictureRef("p1", "image/png")), q.chatPreview().getFirst().pictures());
    }

    // ---- 三条排空理由 ----    @Test
    void urgentDrainsAtAnyLevel() {
        EventQueue q = fresh();
        Queues.push(q, EventTypes.TASK_FINISHED, "<event>任务失败了</event>", T0, true);
        assertTrue(q.ripeness(T0, EventQueue.MAX_LEVEL).ripe(), "档位拉到最沉默也拦不住急件");
    }

    @Test
    void enoughPilesUpDrains() {
        assertFalse(withEvents(2, T0).ripeness(T0, 5).ripe(), "5 档要攒够 5 条");
        assertTrue(withEvents(5, T0).ripeness(T0, 5).ripe());
        assertTrue(withEvents(1, T0).ripeness(T0, 1).ripe(), "1 档一有动静就说");
    }

    @Test
    void sittingTooLongDrainsBelowTheThreshold() {
        // 少了这条,10 档就退化成永久沉默:攒不够 10 件的话那几条会一直躺着
        EventQueue q = withEvents(3, T0);
        assertFalse(q.ripeness(T0 + 60_000L, 10).ripe(), "才一分钟,再等等");
        assertTrue(q.ripeness(T0 + EventQueue.maxWaitMsOf(10), 10).ripe(), "躺够了就得说");
    }

    @Test
    void emptyQueueNeverDrains() {
        EventQueue q = fresh();
        for (int lv = EventQueue.MIN_LEVEL; lv <= EventQueue.MAX_LEVEL; lv++) {
            assertFalse(q.ripeness(T0 + 999_999_999L, lv).ripe(), "档位 " + lv);
        }
    }

    @Test
    void patienceGrowsWithTheLevel() {
        long prev = -1;
        for (int lv = EventQueue.MIN_LEVEL; lv <= EventQueue.MAX_LEVEL; lv++) {
            long wait = EventQueue.maxWaitMsOf(lv);
            assertTrue(wait > prev, "档位越高越沉得住气,档位 " + lv + " 却是 " + wait);
            prev = wait;
        }
        assertTrue(EventQueue.maxWaitMsOf(EventQueue.MAX_LEVEL) <= 60 * 60_000L, "再沉默也不超过一小时");
    }

    @Test
    void levelsAreClampedNotTrusted() {
        // 档位来自配置文件,主人可以手改成任何数
        assertEquals(EventQueue.MIN_LEVEL, EventQueue.clampLevel(0));
        assertEquals(EventQueue.MAX_LEVEL, EventQueue.clampLevel(999));
        assertEquals(EventQueue.MAX_LEVEL, EventQueue.thresholdOf(50), "越界也不能变成无限沉默");
    }

    // ---- 急件叫醒 ----

    @Test
    void wakingPushWakesListenersAndAmbientDoesNot() {
        EventQueue q = fresh();
        java.util.concurrent.atomic.AtomicInteger woken = new java.util.concurrent.atomic.AtomicInteger();
        q.addWakeListener(woken::incrementAndGet);

        Queues.push(q, EventTypes.TALK, "<event kind=\"talk\">[阿岚] 在吗</event>", T0, false);
        Queues.push(q, EventTypes.REFLEX, "<event>本能</event>", T0, false);
        assertEquals(0, woken.get(), "捎带的(AMBIENT、非急件的 NOTICE)不单独叫");

        Queues.push(q, EventTypes.TASK_FINISHED, "<event>下雨了</event>", T0, false);
        assertEquals(1, woken.get(), "会叫醒她的条目一落地就叫,不必是急件");

        Queues.push(q, EventTypes.REFLEX, "<event>被封死了</event>", T0, true);
        assertEquals(2, woken.get(), "急件的 NOTICE 升格后叫");
        assertTrue(q.hasUrgent(), "叫醒不递件,货还在台账上");
    }

    @Test
    void listenerMayRemoveItselfInCallback() {
        // get_events 的停靠者被叫醒即摘钩——回调里摘自己不能炸并发修改
        EventQueue q = fresh();
        java.util.concurrent.atomic.AtomicInteger woken = new java.util.concurrent.atomic.AtomicInteger();
        Runnable[] once = new Runnable[1];
        once[0] = () -> {
            woken.incrementAndGet();
            q.removeWakeListener(once[0]);
        };
        q.addWakeListener(once[0]);

        Queues.push(q, EventTypes.QUERY, "<query>a</query>", T0, true);
        Queues.push(q, EventTypes.QUERY, "<query>b</query>", T0, true);
        assertEquals(1, woken.get(), "摘了自己,第二声不再叫");
    }

    @Test
    void wakeIsSugarStateIsTruth() {
        // 脉冲可以丢,电平不会骗:没人停靠时急件落地,状态随时问得出来
        EventQueue q = fresh();
        Queues.push(q, EventTypes.QUERY, "<query>没人听见</query>", T0, true);

        assertTrue(q.hasUrgent());
        assertTrue(q.ripeness(T0, EventQueue.MAX_LEVEL).ripe(), "有急件即熟,无关有没有人被叫醒");
        assertEquals(1, EventQueue.render(q.takeEntries()).size());
    }

    // ---- 类型表(队列不认识类型) ----

    @Test
    void interruptClearsByTheTableNotByAnIf() {
        EventQueue q = fresh();
        Queues.push(q, EventTypes.QUERY, "<query>去挖铁矿</query>", T0, true);
        Queues.push(q, EventTypes.DEATH, "<event kind=\"death\">你死了</event>", T0, false);

        assertEquals(1, q.clearInterrupted().size(), "清掉被取代的指令");
        assertEquals(0, q.count(EventTypes.QUERY));
        assertEquals(1, q.count(EventTypes.DEATH), "事实不因为按了停止就没发生");
    }

    // ---- 先到先得 ----

    @Test
    void aCallTakesNothingPastTheFirstControlEntry() {
        // 有些条目到了安全点要做的不是"往 user 消息里添一段话"——整理记忆就是。
        // 调模型取件走到它就停下:前面的先走完,它和它后面的留着等它执行。
        EventQueue q = fresh();
        Queues.push(q, EventTypes.TASK_FINISHED, "<event>她挨打了</event>", T0, false);
        Queues.push(q, EventTypes.QUERY, "<query>回来</query>", T0, true);
        Queues.push(q, EventTypes.COMPACT, "整理记忆", T0, true);
        Queues.push(q, EventTypes.QUERY, "<query>整理完再说这句</query>", T0, true);

        List<EventQueue.Entry> head = q.takeForCall(false);

        assertEquals(2, head.size(), "整理之前排着的两条先走");
        assertEquals(2, q.size(), "整理和它后面那句原样留着");
        assertEquals(EventTypes.COMPACT, q.entries().get(0).type(), "整理现在是队首");
    }

    @Test
    void aCallTakesNothingWhenTheHeadIsAControlEntry() {
        // 队首就是整理 —— 说明轮到它了,一条文本都不该被顺出去
        EventQueue q = fresh();
        Queues.push(q, EventTypes.COMPACT, "整理记忆", T0, true);
        Queues.push(q, EventTypes.QUERY, "<query>回来</query>", T0, true);

        assertFalse(q.wantsAnswer(), "墙之前没有要她回应的");
        assertTrue(q.takeForCall(false).isEmpty());
        assertTrue(q.takeForCall(true).isEmpty(), "本来就要调模型也不越过墙");
        assertEquals(2, q.size(), "什么都没取走");
    }

    @Test
    void takeTextSkipsControlEntriesAndLeavesThemQueued() {
        // 外接模型取件:队首的整理是对内脑说的,留着;排在它后面的话照取,不能被它挡住
        EventQueue q = fresh();
        Queues.push(q, EventTypes.COMPACT, "整理记忆", T0, false);
        Queues.push(q, EventTypes.QUERY, "<query>回来</query>", T0, false);
        Queues.push(q, EventTypes.CLEAR, "清空上下文", T0, false);
        Queues.push(q, EventTypes.TASK_FINISHED, "<event>她挨打了</event>", T0, false);

        List<EventQueue.Entry> text = q.takeText();

        assertEquals(List.of(EventTypes.QUERY, EventTypes.TASK_FINISHED),
                text.stream().map(EventQueue.Entry::type).toList(), "文本全取走,按入队顺序");
        assertEquals(List.of(EventTypes.COMPACT, EventTypes.CLEAR),
                q.entries().stream().map(EventQueue.Entry::type).toList(), "控制条目原样留着,先后不变");
        assertTrue(q.takeText().isEmpty(), "只剩控制条目就什么都不动");
        assertEquals(2, q.size());
    }

    @Test
    void aCallThatHappensAnywayLeavesFollowUpsAndEverythingPastTheWall() {
        // 工具结果等着回应的边界:插话照取,接续留着不挡路,控制条目之后的等它执行完
        EventQueue q = fresh();
        Queues.push(q, EventTypes.TASK_FINISHED, "<event>挖到铁了</event>", T0, false);
        Queues.push(q, EventTypes.GOAL, "<goal-progress>还差</goal-progress>", T0, false);
        Queues.push(q, EventTypes.QUERY, "<query>先回来</query>", T0, false);
        Queues.push(q, EventTypes.CLEAR, "清空上下文", T0, false);
        Queues.push(q, EventTypes.QUERY, "<query>清完再说这句</query>", T0, false);

        List<EventQueue.Entry> steer = q.takeForCall(true);

        assertEquals(List.of("<event>挖到铁了</event>", "<query>先回来</query>"),
                steer.stream().map(EventQueue.Entry::text).toList(), "墙之前的插话按入队顺序取走");
        assertEquals(List.of(EventTypes.GOAL, EventTypes.CLEAR, EventTypes.QUERY),
                q.entries().stream().map(EventQueue.Entry::type).toList(), "接续、墙和墙之后的原样留着");
        assertEquals(List.of(EventTypes.GOAL), q.takeForCall(false).stream().map(EventQueue.Entry::type).toList(),
                "本来要停时,只剩接续就是它引起这次调用");
        assertEquals(2, q.size());
    }

    @Test
    void backToBackCompactsCollapseIntoOne() {
        // 连着按了三次:它们是相邻的,合成一次不改变任何可观察的行为
        EventQueue q = fresh();
        for (int i = 0; i < 3; i++) Queues.push(q, EventTypes.COMPACT, "整理记忆", T0, true);
        Queues.push(q, EventTypes.QUERY, "<query>回来</query>", T0, true);

        assertEquals(3, q.nextControls().size(), "只看不取");
        assertEquals(3, q.takeControls().size());
        assertEquals(1, q.size(), "后面那句还排着");
    }

    @Test
    void compactEntriesNeverReachTheModelAsText() {
        // toModel 回 null = "这条不是给模型看的文本",render 因此跳过它。
        // 这是表里<b>已有</b>的表达,不是为整理新造的概念。
        EventQueue q = fresh();
        Queues.push(q, EventTypes.COMPACT, "整理记忆", T0, true);
        Queues.push(q, EventTypes.QUERY, "<query>回来</query>", T0, true);

        assertEquals(List.of("<query>回来</query>"), EventQueue.render(q.takeEntries()));
    }

    @Test
    void chatPreviewShowsOnlyWhatTheTableSaysToShow() {
        EventQueue q = fresh();
        Queues.push(q, EventTypes.TASK_FINISHED, "<event>她挨打了</event>", T0, false);
        Queues.push(q, EventTypes.QUERY, "<query>回来</query>", T0, true);

        assertEquals(List.of("<query>回来</query>"), q.chatPreview().stream().map(EventQueue.Preview::text).toList(),
                "事件不进聊天流——那是表里写的,不是这儿判断的;"
                        + "进得来的原样交出去,画成什么样是渲染那一层的事");
    }

    @Test
    void anUnregisteredTypeFallsBackToRawInsteadOfVanishing() {
        // 注册漏了不该表现成静默丢数据
        EventQueue q = fresh();
        Queues.push(q, "第三方模组的类型", "外面来的一条", T0, false);

        assertEquals(List.of("<events>\n外面来的一条\n</events>"), EventQueue.render(q.takeEntries()));
    }

    @Test
    void thirdPartyTypesJustWork() {
        EventTypes.register(new EventTypes.Type("raid_alert",
                s -> "[袭击] " + s, s -> "⚔ " + s, false, false, EventTypes.Delivery.STEER, false));
        EventQueue q = fresh();
        Queues.push(q, "raid_alert", "村庄被围了", T0, true);

        assertTrue(q.ripeness(T0, EventQueue.MAX_LEVEL).ripe(), "这类不恒急,发送方标了急就是急件");
        assertEquals(List.of("⚔ 村庄被围了"), q.chatPreview().stream().map(EventQueue.Preview::text).toList());
        assertEquals(List.of("<events>\n[袭击] 村庄被围了\n</events>"), EventQueue.render(q.takeEntries()));
    }

    // ---- 排空 ----

    @Test
    void worldEventsComeFirstOwnerWordsLast() {
        // 模型该读到的顺序是“先看清发生了什么，再看主人要什么”——
        // 按入队顺序平铺的话，事件和 query 混着，得它自己从一串杂物里理时间线。
        EventQueue q = fresh();
        Queues.push(q, EventTypes.QUERY, "<query>先说的</query>", T0, true);
        Queues.push(q, EventTypes.TASK_FINISHED, "<event>后到的</event>", T0, false);

        assertEquals(List.of("<events>\n<event>后到的</event>\n</events>",
                "<query>先说的</query>"), EventQueue.render(q.takeEntries()));
        assertTrue(q.isEmpty(), "倒完就空");
    }

    @Test
    void eventsAreSortedByWhenTheyHappened() {
        // 入队顺序≠发生顺序：旧版迁进来的离线事件、死亡期间锁着攒下的，
        // 都是后来才进队的。模型要拿它们理因果，时间必须是对的。
        EventQueue q = fresh();
        Queues.push(q, EventTypes.TASK_FINISHED, "<event>后发生的</event>", T0 + 5_000L, false);
        Queues.push(q, EventTypes.TASK_FINISHED, "<event>先发生的</event>", T0, false);

        assertEquals(List.of("<events>\n<event>先发生的</event>\n"
                + "<event>后发生的</event>\n</events>"), EventQueue.render(q.takeEntries()));
    }

    @Test
    void theOwnersWordsCarryTheGameDateAndTimeTheyWereSaid() {
        // 主人的话带说话那一刻的游戏日期钟点(第 3 天 21:15 = 3 * 24000 + 15250 刻),和世界的事同一种写法
        assertEquals("<query day=\"3\" t=\"21:15\" from=\"player@ab12cd\">去挖铁矿</query>",
                EventQueue.query("去挖铁矿", 3 * 24000L + 15250L, "player@ab12cd"));
    }

    @Test
    void aScheduledQueryIsTheOwnersWordsWithItsSourceOnTheOpeningTag() {
        String scheduled = EventQueue.scheduledQuery("看看炉子", 3 * 24000L + 15250L, "player@ab12cd");

        assertEquals(List.of("看看炉子"), com.dwinovo.numen.api.agent.llm.QueryMarkup.queries(scheduled));
        assertTrue(com.dwinovo.numen.api.agent.llm.QueryMarkup.scheduled(scheduled));
        assertFalse(com.dwinovo.numen.api.agent.llm.QueryMarkup.scheduled(EventQueue.query("看看炉子", 0L, "player@ab12cd")));
        assertFalse(com.dwinovo.numen.api.agent.llm.QueryMarkup.scheduled(scheduled + "\n" + EventQueue.query("过来", 0L, "player@ab12cd")),
                "a message with the owner's own words in it is not shown as scheduled");
    }

    @Test
    void theNoteForDroppedEntriesCarriesTheTimeItWasWrittenAndTheCountItSays() {
        String note = EventQueue.droppedNote(2, 24000L);

        assertTrue(note.contains("<event kind=\"dropped\" day=\"1\" t=\"06:00\">"), note);
        assertEquals(2, EventQueue.droppedCount(note), "the count is read back from the same sentence");
        assertEquals(0, EventQueue.droppedCount("<event kind=\"talk\">something else</event>"));
    }

    // ---- 上限:服务端存条目时挤哪一条 ----

    @Test
    void whenFullAmbientGoesFirstAndTheOldestOfThemFirst() {
        // 捎带的话(服务端广播、旁听)刷满了队:先让位的是它们,更老的任务收尾与控制命令都留着
        List<EventQueue.Entry> queued = List.of(
                new EventQueue.Entry(EventTypes.TASK_FINISHED, "<event>矿挖完了</event>", T0, false),
                new EventQueue.Entry(EventTypes.COMPACT, "整理", T0 + 1, false),
                new EventQueue.Entry(EventTypes.SERVER_MESSAGE, "<event>广播0</event>", T0 + 2, false),
                new EventQueue.Entry(EventTypes.SERVER_MESSAGE, "<event>广播1</event>", T0 + 3, false));

        assertEquals(2, EventQueue.evictee(queued), "task endings and control commands do not give way to broadcasts");
    }

    @Test
    void withoutAmbientTheOldestGoes() {
        List<EventQueue.Entry> queued = List.of(
                new EventQueue.Entry(EventTypes.TASK_FINISHED, "<event>一</event>", T0, false),
                new EventQueue.Entry(EventTypes.DEATH, "<event>二</event>", T0 + 1, true),
                new EventQueue.Entry(EventTypes.TASK_FINISHED, "<event>三</event>", T0 + 2, false));

        assertEquals(0, EventQueue.evictee(queued), "no ambient: the oldest goes");
    }

    // ---- 服务端队列的镜像 ----

    @Test
    void anEntryIsAcceptedOnceBySeqAndTheUrgencyRuleAppliesOnTheWayIn() {
        EventQueue q = new EventQueue();
        EventQueue.Entry talk = new EventQueue.Entry(EventTypes.TALK, "<event kind=\"talk\">[阿岚] 在吗</event>", T0, true, null, 4L, null);

        assertFalse(q.accept(talk), "overheard talk never wakes her however the sender marked it");
        assertFalse(q.accept(talk), "the same seq twice is the same entry");

        assertEquals(1, q.size());
        assertFalse(q.entries().get(0).urgent());
    }

    @Test
    void reseatingReplacesTheQueueWithTheServersAndKeepsOnlyWhatIsNewerThanTheSnapshot() {
        EventQueue q = new EventQueue();
        q.accept(new EventQueue.Entry(EventTypes.TASK_FINISHED, "旧的,已经不在服务端了", T0, false, null, 1L, null));
        q.accept(new EventQueue.Entry(EventTypes.TASK_FINISHED, "快照之后到的", T0, false, null, 9L, null));

        q.reset(List.of(new EventQueue.Entry(EventTypes.TASK_FINISHED, "服务端的", T0, false, null, 2L, null),
                new EventQueue.Entry(EventTypes.TASK_FINISHED, "服务端的另一条", T0, false, null, 3L, null)));

        assertEquals(List.of(2L, 3L, 9L), q.entries().stream().map(EventQueue.Entry::seq).toList());
    }

    @Test
    void whatTheServerEvictedLeavesTheMirrorToo() {
        EventQueue q = new EventQueue();
        for (long seq = 1; seq <= 3; seq++) {
            q.accept(new EventQueue.Entry(EventTypes.TASK_FINISHED, "<event>" + seq + "</event>", T0, false, null, seq, null));
        }

        q.evicted(List.of(1L, 3L));

        assertEquals(List.of(2L), q.entries().stream().map(EventQueue.Entry::seq).toList());
    }

    @Test
    void whatIsTakenReportsItsSeqsSoTheyCanLeaveTheServersQueueWithTheRowsTheyBecame() {
        EventQueue q = new EventQueue();
        q.accept(new EventQueue.Entry(EventTypes.QUERY, "<query>喂</query>", T0, true, null, 7L, null));
        q.accept(new EventQueue.Entry(EventTypes.TASK_FINISHED, "<event>活干完了</event>", T0 + 1, false, null, 8L, null));

        List<EventQueue.Entry> taken = q.takeForCall(false);

        assertEquals(List.of(7L, 8L), EventQueue.seqsOf(taken));
        assertTrue(q.isEmpty(), "taking does not leave the entries behind");
    }

    @Test
    void blankInputIsIgnored() {
        EventQueue q = fresh();
        Queues.push(q, EventTypes.QUERY, "", T0, true);
        Queues.push(q, EventTypes.QUERY, "   ", T0, true);
        Queues.push(q, EventTypes.QUERY, null, T0, true);
        assertTrue(q.isEmpty());
    }

    // ---- 知会(NOTICE):平时捎带,发送方标了急件才叫醒 ----

    /** 同一种事的常态:攒多少条、躺多久都不开轮,跟着别的事的那一轮走。 */
    @Test
    void aNoticeSentCalmlyNeverRipensButRidesAlong() {
        EventQueue q = fresh();
        int notices = EventQueue.thresholdOf(1) * 3;
        for (int i = 0; i < notices; i++) {
            assertFalse(Queues.push(q, EventTypes.REFLEX, "<event kind=\"reflex\">第" + i + "回</event>", T0, false));
        }
        assertFalse(q.ripeness(T0 + EventQueue.maxWaitMsOf(1) * 10, 1).ripe());
        assertFalse(q.wantsAnswer());

        Queues.push(q, EventTypes.QUERY, "<query>在吗</query>", T0 + 1, false);
        assertEquals(notices + 1, q.takeForCall(false).size(), "知会跟着主人那一轮全带走");
        assertTrue(q.isEmpty());
    }

    /** 险情:发送方标了急件,这一条就叫醒她,按插话办。 */
    @Test
    void aNoticeSentUrgentWakesHer() {
        EventQueue q = fresh();
        assertTrue(Queues.push(q, EventTypes.REFLEX, "<event kind=\"reflex\">被封在水下了</event>", T0, true));
        assertEquals(EventQueue.Ripeness.Why.URGENT, q.ripeness(T0, 1).why());
        assertEquals(1, q.takeForCall(false).size());
    }

    // ---- 捎带(AMBIENT):听得见,但不为它开一轮 ----

    /** 群聊的不变量守在这一处:发送方怎么标,旁听到的话都不是急件。 */
    @Test
    void overheardTalkIsNeverUrgentNoMatterWhatTheSenderSays() {
        EventQueue q = fresh();
        assertFalse(Queues.push(q, EventTypes.TALK, "<event kind=\"talk\">[阿岚] 我去东边</event>", T0, true),
                "捎带的条目不可能是急件");
        assertFalse(q.ripeness(T0, 1).ripe(), "主动性拉到最高也不该为一句旁听开一轮");
    }

    /** 攒多少条、躺多久都不算数——熟度只数那些本来就该叫醒她的。 */
    @Test
    void overheardTalkNeverRipens() {
        EventQueue q = fresh();
        for (int i = 0; i < EventQueue.thresholdOf(1) * 3; i++) {
            Queues.push(q, EventTypes.TALK, "<event kind=\"talk\">[阿岚] 第" + i + "句</event>", T0, false);
        }
        assertFalse(q.ripeness(T0, 1).ripe(), "条数再多也不开轮");
        assertFalse(q.ripeness(T0 + EventQueue.maxWaitMsOf(1) * 10, 1).ripe(), "躺再久也不开轮");
    }

    /** 但别的事把她叫醒时,躺着的旁听跟着那一轮一起走——这就是它免费的原因。 */
    @Test
    void overheardTalkRidesAlongOnSomeoneElsesWakeUp() {
        EventQueue q = fresh();
        Queues.push(q, EventTypes.TALK, "<event kind=\"talk\">[阿岚] 我去东边</event>", T0, false);
        assertFalse(q.ripeness(T0, 1).ripe());

        Queues.push(q, EventTypes.QUERY, "<query>回来吃饭</query>", T0 + 1, false);
        assertTrue(q.ripeness(T0 + 1, 1).ripe(), "主人说话了,这一轮该开");

        List<String> out = EventQueue.render(q.takeForCall(false));
        assertTrue(String.join("\n", out).contains("[阿岚] 我去东边"), "旁听到的话要跟着这一轮进去");
        assertTrue(q.isEmpty(), "循环取件时带走了它,不会躺在队里越攒越多");
    }

    /** 本来就要调模型的边界(工具结果等着回应)上,旁听同样捎带进去。 */
    @Test
    void overheardTalkRidesAlongOnACallThatHappensAnyway() {
        EventQueue q = fresh();
        Queues.push(q, EventTypes.TALK, "<event kind=\"talk\">[阿岚] 我去东边</event>", T0, false);

        assertEquals(List.of(EventTypes.TALK), q.takeForCall(true).stream().map(EventQueue.Entry::type).toList());
    }

    /** 本来要停的时候,只剩旁听不是再调一次模型的理由——那就是同伴唤醒了同伴。 */
    @Test
    void overheardTalkAloneCausesNoCall() {
        EventQueue q = fresh();
        Queues.push(q, EventTypes.TALK, "<event kind=\"talk\">[阿岚] 在吗</event>", T0, false);

        assertFalse(q.wantsAnswer());
        assertTrue(q.takeForCall(false).isEmpty(), "不调模型就一条都不取");
        assertEquals(1, q.size(), "留着等别的事叫醒她");
    }

    /** 队里只剩旁听时不是"空",只是不值得开轮——别让它被当成没有东西可取。 */
    @Test
    void aQueueHoldingOnlyOverheardTalkIsStillNotEmpty() {
        EventQueue q = fresh();
        Queues.push(q, EventTypes.TALK, "<event kind=\"talk\">[阿岚] 在吗</event>", T0, false);
        assertFalse(q.isEmpty());
        assertFalse(q.ripeness(T0, 1).ripe());
        assertFalse(q.hasWaking(), "它开不起一次 run");
    }

    // ---- 控制条目不叫醒她,也就谈不上急 ----

    @Test
    void controlEntriesAreNeverUrgentNoMatterWhatTheSenderSays() {
        EventQueue q = fresh();
        java.util.concurrent.atomic.AtomicInteger woken = new java.util.concurrent.atomic.AtomicInteger();
        q.addWakeListener(woken::incrementAndGet);

        assertFalse(Queues.push(q, EventTypes.CLEAR, "清空上下文", T0, true));
        assertFalse(Queues.push(q, EventTypes.COMPACT, "整理记忆", T0, true));

        assertFalse(q.hasUrgent());
        assertFalse(q.ripeness(T0, EventQueue.MIN_LEVEL).ripe(), "控制命令不是开 run 的理由");
        assertFalse(q.hasWaking());
        assertEquals(0, woken.get(), "外接大脑的长轮询不为它醒");
    }

    /** 存下的急件标记是存它的那一版定的:快照里的条目同样过收进队列的那一条规则。 */
    @Test
    void aSnapshotPassesTheSameUrgencyRuleAsAnArrival() {
        List<EventQueue.Entry> snapshot = List.of(
                new EventQueue.Entry(EventTypes.TALK, "<event kind=\"talk\">[阿岚] 在吗</event>", T0, true, null, 1L, null),
                new EventQueue.Entry(EventTypes.CLEAR, "清空上下文", T0 + 1, true, null, 2L, null),
                new EventQueue.Entry(EventTypes.TASK_FINISHED, "<event>任务失败了</event>", T0 + 2, true, null, 3L, null),
                new EventQueue.Entry(EventTypes.QUERY, "<query>在吗</query>", T0 + 3, false, null, 4L, null));
        EventQueue q = new EventQueue();
        q.reset(snapshot);

        assertEquals(List.of(false, false, true, true), q.entries().stream().map(EventQueue.Entry::urgent).toList(),
                "旁听与控制命令不急;世界的事照发送方;主人的话恒急");
    }

    @Test
    void aQueryAlwaysNamesItsSpeakerAndTheEntryRemembersWhoSpokeAcrossTheQueueAndTheWire() {
        EventQueue.Entry said = EventQueue.said("过来", 3 * 24000L + 15250L, "player@ab12cd (Steve)", null, 5L);

        assertEquals("<query day=\"3\" t=\"21:15\" from=\"player@ab12cd (Steve)\">过来</query>", said.text());
        assertEquals("player@ab12cd (Steve)", said.speaker());
        assertEquals("player@ab12cd", said.speakerId(), "the row records the identity without the name");
        assertEquals(List.of("过来"), com.dwinovo.numen.api.agent.llm.QueryMarkup.queries(said.text()));
        assertEquals("player@ab12cd (Steve)", EventQueue.Entry.fromJson(said.toJson()).speaker(), "it travels in the entry's JSON");
    }

    @Test
    void aWordsEntryQueuedKeepsItsSpeakerInTheQueue() {
        EventQueue q = new EventQueue();

        Queues.push(q, EventTypes.QUERY, "<query>x</query>", T0, true, null, "player@ab12cd (Steve)");
        Queues.push(q, EventTypes.TASK_FINISHED, "done", T0, false);

        assertEquals(java.util.Arrays.asList("player@ab12cd", null), q.entries().stream().map(EventQueue.Entry::speakerId).toList());
        assertEquals("player@ab12cd", q.chatPreview().get(0).speaker());
    }
}
