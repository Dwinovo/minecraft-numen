package com.dwinovo.numen.api.agent.loop;

import com.dwinovo.numen.api.agent.http.CancelToken;
import com.dwinovo.numen.api.agent.inbox.EventQueue;
import com.dwinovo.numen.api.agent.inbox.EventTypes;
import com.dwinovo.numen.api.agent.llm.ConvoState;
import com.dwinovo.numen.api.agent.llm.ProtocolView;
import com.dwinovo.numen.api.agent.llm.ToolOutcome;
import com.dwinovo.numen.api.agent.provider.AssistantTurn;
import com.dwinovo.numen.api.agent.provider.LlmToolCall;
import com.dwinovo.numen.api.agent.provider.Usage;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 循环内核的行为。假端口与喂回调的小工具在 {@link LoopHarness}。 */
class AgentLoopTest extends LoopHarness {

    private static final Cause NETWORK = Cause.of(Cause.NETWORK);
    private static final Cause UNBOUND = Cause.of(Cause.UNBOUND);

    // ---- 外接大脑 ----

    @Nested
    class ExternalBrain {

        @Test
        void saidIsAReplyInTheHistoryWithoutARun() {
            loop.said(new AssistantTurn("收到", List.of(), null));

            assertEquals("收到", ((ConvoState.Msg.Assistant) transcript.lastMessage()).turn().content());
            assertEquals(1, eventsOf(LoopEvent.AssistantMessage.class).size());
            assertTrue(eventsOf(LoopEvent.RunStarted.class).isEmpty());
            assertTrue(model.calls.isEmpty());
        }

        @Test
        void asideIsOnlyFreeWhenNeitherARunNorAnotherAsideIsInFlight() {
            assertTrue(loop.asideFree());
            assertTrue(loop.runAside(new LlmToolCall("ext-a", "Lua", "{}"), result -> { }));
            assertFalse(loop.asideFree());
            assertFalse(loop.runAside(new LlmToolCall("ext-b", "Lua", "{}"), result -> { }));
        }
    }

    // ---- 订阅者隔离 ----

    @Nested
    class Subscribers {

        @Test
        void aThrowingSubscriberDoesNotKeepTheOthersFromEventsOrStopTheStep() {
            List<LoopEvent> after = new ArrayList<>();
            loop.subscribe(e -> {
                throw new IllegalStateException("订阅者写坏了");
            });
            loop.subscribe(after::add);

            ownerSays("过来");

            assertEquals(1, model.calls.size(), "内核的这一步照常走完,模型照样被调用");
            assertFalse(events.isEmpty());
            assertEquals(events, after, "排在出错者前后的订阅者收到同样的事件");
        }
    }

    // ---- 开 run 的时机 ----

    @Nested
    class WhenARunStarts {

        @Test
        void idleUrgentStartsARunRightAway() {
            ownerSays("过来");

            assertEquals(1, model.calls.size());
            assertTrue(model.last().lastUser().contains("<query day=\"0\" t=\"06:00\" from=\"player@000001 (Owner)\">过来</query>"));
            assertEquals(1, eventsOf(LoopEvent.RunStarted.class).size());
            assertTrue(eventsOf(LoopEvent.TurnStarted.class).get(0).ownerSpoke(), "主人开口:语音硬停上一轮");
            assertEquals(Phase.MODEL, loop.status().phase());
        }

        @Test
        void ambientEventsWaitForCountOrAge() {
            worldEvent("刮风了", false);
            worldEvent("下雨了", false);
            assertTrue(model.calls.isEmpty(), "3 档要攒够 3 条");
            worldEvent("打雷了", false);
            assertEquals(1, model.calls.size(), "攒够了");
            String injected = model.last().lastUser();
            assertTrue(injected.contains("刮风了") && injected.contains("打雷了"), "攒的一次全带走");
            assertFalse(eventsOf(LoopEvent.TurnStarted.class).get(0).ownerSpoke(), "世界的事不算主人开口");
        }

        @Test
        void aLonelyEventGoesOutOnceItHasWaitedLongEnough() {
            worldEvent("鸡下蛋了", false);
            loop.tick();
            assertTrue(model.calls.isEmpty());

            host.now = T0 + EventQueue.maxWaitMsOf(host.level);
            loop.tick();

            assertEquals(1, model.calls.size(), "躺够了就开 run");
        }

        @Test
        void tickingWhileNothingIsRipeProducesNothing() {
            worldEvent("鸡下蛋了", false);
            events.clear();
            for (int i = 0; i < 1000; i++) {
                loop.tick();
            }
            assertTrue(model.calls.isEmpty());
            assertTrue(events.isEmpty(), "每 tick 推进一次不该有任何输出");
        }

        @Test
        void preambleRidesInFrontOfTheInjectedMessage() {
            host.preamble = "<memory count=\"1/50\">base | D12 world | 家在东边</memory>";
            ownerSays("箱子在哪");

            String injected = model.last().lastUser();
            assertTrue(injected.startsWith("<memory"), "札记索引垫在最前");
            assertTrue(injected.endsWith("<query day=\"0\" t=\"06:00\" from=\"player@000001 (Owner)\">箱子在哪</query>"), "主人的话垫底");
        }
    }

    // ---- 停牌 ----

    @Nested
    class Holds {

        @Test
        void afterStopUrgentInputDoesNotStartARunOrSayAnything() {
            ownerSays("去挖矿");
            loop.halt(HaltReason.OWNER_STOP);
            assertEquals(Hold.OWNER_STOP, loop.hold());
            events.clear();

            worldEvent("任务结束了", true);
            for (int i = 0; i < 200; i++) {
                loop.tick();
            }

            assertEquals(1, model.calls.size(), "停牌时急件不开 run");
            assertTrue(events.isEmpty(), "停牌时不刷任何输出");

            ownerSays("回来吧");

            assertNull(loop.hold(), "主人说话解开停止");
            assertEquals(2, model.calls.size());
            String injected = model.last().lastUser();
            assertTrue(injected.contains("任务结束了") && injected.contains("<query day=\"0\" t=\"06:00\" from=\"player@000001 (Owner)\">回来吧</query>"),
                    "停牌期间收下的事件跟着主人的话一起走");
        }

        @Test
        void blockedEndpointKeepsTheWordsQueuedAndSaysWhyOnce() {
            model.unavailable = UNBOUND;
            ownerSays("你好");

            assertTrue(model.calls.isEmpty());
            assertEquals(Hold.BLOCKED, loop.hold());
            LoopEvent.HoldChanged blocked = eventsOf(LoopEvent.HoldChanged.class).get(0);
            assertEquals(Hold.BLOCKED, blocked.hold());
            assertEquals(UNBOUND, blocked.cause(), "原因随事件交出去");
            assertEquals(1, inbox.count(EventTypes.QUERY), "没发出去的话还在队里");
            assertTrue(transcript.snapshot().isEmpty(), "端点检查在注入之前");

            events.clear();
            worldEvent("天黑了", true);
            for (int i = 0; i < 100; i++) {
                loop.tick();
            }
            assertTrue(model.calls.isEmpty(), "急件解不开配置问题");
            assertTrue(events.isEmpty());

            model.unavailable = null;
            loop.bindingChanged();

            assertEquals(1, model.calls.size(), "绑定变更解开");
            assertTrue(model.last().lastUser().contains("<query day=\"0\" t=\"06:00\" from=\"player@000001 (Owner)\">你好</query>"));
        }

        @Test
        void ownerSpeakingAgainRetriesTheEndpointAndSaysWhyAgain() {
            model.unavailable = Cause.of(Cause.NO_KEY, "测试档案");
            ownerSays("你好");
            ownerSays("在吗");

            assertEquals(2, eventsOf(LoopEvent.HoldChanged.class).stream()
                    .filter(e -> e.hold() == Hold.BLOCKED).count(), "每次主人开口都重新检查、重新告诉他");
            assertTrue(model.calls.isEmpty());
        }

        @Test
        void blockedHoldUncoveredAgainStillCarriesItsReason() {
            model.unavailable = UNBOUND;
            ownerSays("你好");
            loop.halt(HaltReason.REMOVED, "被踢");
            events.clear();

            loop.respawned();

            LoopEvent.HoldChanged back = eventsOf(LoopEvent.HoldChanged.class).get(0);
            assertEquals(Hold.BLOCKED, back.hold());
            assertEquals(UNBOUND, back.cause(), "遮住又解开后重新露出的停牌,原因还在");
        }

        @Test
        void failedIsReleasedByUrgentInputButNotByAmbientInput() {
            ownerSays("挖矿");
            model.last().fail(NETWORK);
            model.last().fail(NETWORK);
            assertEquals(Hold.FAILED, loop.hold());

            worldEvent("刮风了", false);
            worldEvent("下雨了", false);
            worldEvent("打雷了", false);
            assertEquals(2, model.calls.size(), "非急件不解开失败");

            worldEvent("任务结束了", true);

            assertNull(loop.hold());
            assertEquals(3, model.calls.size(), "急件解开失败");
        }
    }

    // ---- 控制条目 ----

    @Nested
    class ControlEntries {

        @Test
        void clearRunsImmediatelyAfterStop() {
            ownerSays("去挖矿");
            loop.halt(HaltReason.OWNER_STOP);

            control(EventTypes.CLEAR);

            assertEquals(1, memory.clears, "按了停止再清空,当场就清");
            assertTrue(eventsOf(LoopEvent.TranscriptBoundary.class).stream()
                    .anyMatch(e -> e.kind() == LoopEvent.Boundary.CLEAR));
            assertEquals(Hold.OWNER_STOP, loop.hold(), "清空不解开停止");
        }

        @Test
        void controlWaitsWhileDead() {
            loop.halt(HaltReason.DEATH, "摔死");
            control(EventTypes.CLEAR);
            loop.tick();
            assertEquals(0, memory.clears, "死着不执行");

            loop.respawned();
            assertEquals(1, memory.clears);
        }

        @Test
        void controlWaitsWhileExternallyDriven() {
            host.external = true;
            control(EventTypes.COMPACT);
            loop.tick();
            assertTrue(model.calls.isEmpty(), "外接驾驶时不执行");

            host.external = false;
            loop.tick();
            assertEquals(List.of(false), memory.compactions, "交还后执行手动整理");
        }

        @Test
        void theFocusTheOwnerAttachedReachesTheCompaction() {
            control(EventTypes.COMPACT, EventTypes.controlText("compact", "坐标别丢"));

            assertEquals(List.of(false), memory.compactions);
            assertEquals(List.of("坐标别丢"), memory.focuses);
        }

        @Test
        void aCompactionWithoutAFocusAsksForNone() {
            control(EventTypes.COMPACT);

            assertEquals(List.of(""), memory.focuses);
        }

        /** 一轮被切开时整理有两份摘要请求:一份一份发,都答完才落地。 */
        @Test
        void aSplitTurnSendsItsSummaryRequestsOneAfterAnother() {
            memory.compactRequests = List.of(
                    new ModelRequest(List.of(new ConvoState.Msg.User("历史")), List.of(), "compact"),
                    new ModelRequest(List.of(new ConvoState.Msg.User("前缀")), List.of(), "compact"));

            control(EventTypes.COMPACT);

            assertEquals(1, model.calls.size(), "先发第一份");
            model.last().say("历史摘要");
            assertEquals(2, model.calls.size(), "答完一份再发下一份");
            assertEquals(0, memory.applied, "还没答完,历史不动");
            model.last().say("前缀摘要");
            assertEquals(1, memory.applied);
            assertEquals(List.of(LoopEvent.Purpose.COMPACT, LoopEvent.Purpose.COMPACT),
                    eventsOf(LoopEvent.ModelUsed.class).stream().map(LoopEvent.ModelUsed::purpose).toList());
        }

        @Test
        void aFailureInTheSecondSummaryRequestLeavesTheHistoryAlone() {
            memory.compactRequests = List.of(
                    new ModelRequest(List.of(new ConvoState.Msg.User("历史")), List.of(), "compact"),
                    new ModelRequest(List.of(new ConvoState.Msg.User("前缀")), List.of(), "compact"));
            control(EventTypes.COMPACT);
            model.last().say("历史摘要");

            model.last().fail(NETWORK);

            assertEquals(0, memory.applied);
            assertEquals(1, memory.failures.size());
            assertNull(loop.status().phase());
        }

        @Test
        void manualCompactionHoldsOffRunsUntilItLands() {
            control(EventTypes.COMPACT);
            Call compaction = model.last();
            assertEquals(Phase.COMPACT, loop.status().phase());
            compaction.stream("摘要写到一半");
            assertTrue(loop.status().compactProgress() > 0.0, "进度随摘要字数往上走");

            ownerSays("好了没");
            assertEquals(1, model.calls.size(), "整理期间不开 run");

            compaction.say("<summary>之前挖了矿</summary>");

            assertEquals(1, memory.applied);
            assertEquals(2, model.calls.size(), "落地后排着的话开 run");
            assertEquals(1, eventsOf(LoopEvent.RunStarted.class).size(), "手动整理本身不算一次 run");
        }

        @Test
        void aManualCompactionWithNothingToCompactSendsNoRequestAndLeavesTheLoopIdle() {
            memory.nothingToCompact = true;
            control(EventTypes.COMPACT);

            assertEquals(List.of(false), memory.compactions);
            assertTrue(model.calls.isEmpty(), "没有可压的就不发摘要请求");
            assertNull(loop.status().phase());

            ownerSays("好了没");
            assertEquals(1, model.calls.size(), "之后的话照常开 run");
        }

        @Test
        void wordsBehindAControlEntryWaitForIt() {
            ownerSays("去挖矿");
            Call first = model.last();
            control(EventTypes.CLEAR);
            ownerSays("清完再说这句");

            first.say("好的");

            assertEquals(1, memory.clears, "run 结束后先执行清空");
            assertEquals(2, model.calls.size());
            List<ConvoState.Msg> sent = model.last().request().messages();
            assertEquals(1, sent.size(), "排在清空后面的话进全新的上下文");
            assertTrue(model.last().lastUser().contains("清完再说这句"));
        }

        @Test
        void ownerWordsQueuedAheadOfAClearAreAnsweredFirstInTheOldContext() {
            transcript.addUser("<query>很久以前的话</query>");
            transcript.addAssistant(new AssistantTurn("很久以前的回答", List.of(), null));
            loop.produce(List.of(
                    new EventQueue.Entry(EventTypes.QUERY, "<query>先回答这句</query>", 0, false),
                    new EventQueue.Entry(EventTypes.CLEAR, "清空上下文", 0, false)));

            assertEquals(1, model.calls.size(), "插话排在清空前面:先开 run");
            assertEquals(0, memory.clears, "清空等这次 run 答完");
            assertTrue(model.last().request().messages().size() > 1, "答的时候旧上下文还在");

            model.last().say("好");

            assertEquals(1, memory.clears, "答完再清");
            assertTrue(transcript.snapshot().isEmpty());
            assertTrue(inbox.isEmpty());
        }

        @Test
        void aClearBehindOverheardTalkRunsWithoutCallingTheModel() {
            overhears("[阿岚] 我去东边");
            overhears("[阿岚] 东边有铁");
            events.clear();

            control(EventTypes.CLEAR);

            assertEquals(1, memory.clears, "旁听挡不住清空");
            assertTrue(model.calls.isEmpty(), "也不为旁听调模型");
            assertTrue(eventsOf(LoopEvent.RunStarted.class).isEmpty(), "不开空轮");
            assertTrue(inbox.isEmpty(), "清空之前听见的属于被清掉的那段上下文");
        }

        @Test
        void aCompactionBehindOverheardTalkKeepsTheTalkForTheNextCall() {
            overhears("[阿岚] 我去东边");

            control(EventTypes.COMPACT);

            assertEquals(Phase.COMPACT, loop.status().phase(), "旁听挡不住整理");
            model.last().say("<summary>之前挖了矿</summary>");
            assertEquals(1, model.calls.size(), "整理完不为旁听开 run");
            assertEquals(1, inbox.count(EventTypes.TALK), "整理只换历史,排着的旁听照旧留着");

            ownerSays("在吗");
            assertTrue(model.last().lastUser().contains("[阿岚] 我去东边"), "跟下一次调用走");
        }

        @Test
        void anUnripeEventAheadDoesNotHoldTheClearBackNorGetsAModelCallForIt() {
            worldEvent("鸡下蛋了", false);

            control(EventTypes.CLEAR);

            assertEquals(1, memory.clears, "攒不熟的事不挡清空");
            assertTrue(model.calls.isEmpty(), "清空不是为它开 run 的理由");
            assertEquals(1, inbox.count(EventTypes.TASK_FINISHED), "要她回应的事留着,清完进新的上下文");
        }

        @Test
        void aClearAfterStopIsNotHeldBackByTheStoppedTaskReport() {
            ownerSays("去挖矿");
            loop.halt(HaltReason.OWNER_STOP);
            worldEvent("task stopped", true);   // 叫停身体的回执,停牌压着不开 run

            control(EventTypes.CLEAR);

            assertEquals(1, memory.clears, "停止之后清空立即执行");
            assertEquals(1, model.calls.size());
            assertEquals(Hold.OWNER_STOP, loop.hold());
            assertEquals(1, inbox.count(EventTypes.TASK_FINISHED), "回执留着,主人再开口时跟着走");
        }

        @Test
        void tenThousandOverheardLinesAndAClearTakeOneStep() {
            EventQueue big = new EventQueue();
            AgentLoop crowded = new AgentLoop("crowded", model, tools, transcript, big, memory, host);
            List<EventQueue.Entry> batch = new ArrayList<>();
            for (int i = 0; i < 10_000; i++) {
                batch.add(new EventQueue.Entry(EventTypes.TALK, "<event kind=\"talk\">[阿岚] 第" + i + "句</event>", 0, true));
            }
            batch.add(new EventQueue.Entry(EventTypes.CLEAR, "清空上下文", 0, true));

            crowded.arrived(batch);

            assertEquals(1, memory.clears);
            assertTrue(model.calls.isEmpty());
            assertTrue(big.isEmpty());
        }
    }

    // ---- 推进不递归 ----

    @Nested
    class PumpDoesNotRecurse {

        /**
         * 端口当场回话时,一次 run 在开它的那一步里就结束了;接下来的清空、下一句话、再下一次清空……
         * 都是推进里同步发生的。它们一圈一圈接着走,调用栈不随圈数变深。
         */
        @Test
        void thousandsOfSynchronousRunsAndClearsDoNotGrowTheStack() {
            int pairs = 20_000;
            EventQueue big = new EventQueue();
            AgentLoop busy = new AgentLoop("busy", model, tools, transcript, big, memory, host);
            List<EventQueue.Entry> batch = new ArrayList<>();
            for (int i = 0; i < pairs; i++) {
                batch.add(new EventQueue.Entry(EventTypes.QUERY, "<query>第" + i + "句</query>", 0, false));
                batch.add(new EventQueue.Entry(EventTypes.CLEAR, "清空上下文", 0, false));
            }
            model.replyAtOnce = "好";

            busy.arrived(batch);

            assertEquals(pairs, model.calls.size(), "每句话答一次");
            assertEquals(pairs, memory.clears, "每次清空都执行了,顺序不乱");
            assertTrue(big.isEmpty());
            assertNull(busy.status().phase());
        }
    }

    // ---- 读回来的收件箱 ----

    @Nested
    class ReseatedQueue {

        /** 真机上崩掉的那一份:别的同伴在群里说了 23 句,躺了四天多,最后一条是主人按的清空(当时记成了急件)。 */
        @Test
        void overheardTalkThenAClearIsClearedOnTheFirstStepWithoutAModelCall() {
            long fourDays = 4L * 24 * 3600_000L + 12 * 3600_000L;
            List<EventQueue.Entry> disk = new ArrayList<>();
            for (int i = 0; i < 23; i++) {
                disk.add(new EventQueue.Entry(EventTypes.TALK,
                        "<event kind=\"talk\">[阿岚] 第" + i + "句</event>", T0 - fourDays + i, false));
            }
            disk.add(new EventQueue.Entry(EventTypes.CLEAR, "清空上下文", T0, true));
            EventQueue restored = new EventQueue();
            long seq = 0;
            List<EventQueue.Entry> snapshot = new ArrayList<>();
            for (EventQueue.Entry e : disk) {
                snapshot.add(e.withSeq(++seq));
            }
            restored.reset(snapshot);
            AgentLoop reopened = new AgentLoop("reopened", model, tools, transcript, restored, memory, host);
            reopened.subscribe(events::add);
            transcript.addUser("<query>旧话</query>");

            reopened.tick();

            assertEquals(1, memory.clears, "第一次推进就把清空执行了");
            assertTrue(model.calls.isEmpty(), "不为旁听调模型");
            assertTrue(eventsOf(LoopEvent.RunStarted.class).isEmpty(), "不开空轮");
            assertTrue(restored.isEmpty(), "队里也清干净了");

            events.clear();
            for (int i = 0; i < 100; i++) {
                reopened.tick();
            }
            assertTrue(events.isEmpty(), "之后每 tick 什么也不做");
        }
    }

    // ---- run 里的插话与接续 ----

    @Nested
    class SteeringAndFollowUp {

        @Test
        void ownerWordsDuringToolsWaitForTheBatchThenMergeIntoOneMessage() {
            ownerSays("去挖矿");
            model.last().callTools(tool("c1"), tool("c2"));

            ownerSays("第一句");
            ownerSays("第二句");
            ownerSays("第三句");
            assertEquals(1, model.calls.size());
            assertTrue(tools.cancels.isEmpty(), "插话不打断工具");

            tools.finish("c1");
            assertEquals(1, model.calls.size(), "这批还没结算完");
            tools.finish("c2");

            assertEquals(2, model.calls.size(), "结算后调下一次模型");
            List<ConvoState.Msg> sent = model.last().request().messages();
            assertInstanceOf(ConvoState.Msg.Tool.class, sent.get(sent.size() - 2));
            String merged = ((ConvoState.Msg.User) sent.get(sent.size() - 1)).content();
            assertTrue(merged.indexOf("第一句") < merged.indexOf("第二句")
                    && merged.indexOf("第二句") < merged.indexOf("第三句"), "三句合成一条,顺序不变");
            assertTrue(eventsOf(LoopEvent.TurnStarted.class).get(1).ownerSpoke());
        }

        /** 工具口在等身体收尾时要看见进了队列的每一条:收尾让它接着派,急件让它不再等。急不急是队列算的。 */
        @Test
        void inputWhileToolsRunReachesTheToolPortWithItsUrgency() {
            worldEvent("闲着时到的", false);
            ownerSays("去挖矿");
            assertTrue(tools.arrivals.isEmpty(), "没有一批在跑,不转");

            model.last().callTools(tool("c1"), tool("c2"));
            worldEvent("t3 挖完了", false);
            ownerSays("停一下");
            overhears("旁边有人说话");
            assertEquals(List.of(EventTypes.TASK_FINISHED, EventTypes.QUERY + " urgent", EventTypes.TALK),
                    tools.arrivals, "发送方标急也没用的旁听不急,主人的话恒急");

            tools.finish("c1");
            tools.finish("c2");
            ownerSays("好了");
            assertEquals(3, tools.arrivals.size(), "这批结算之后不再转");
        }

        @Test
        void aContinuationTurnDoesNotCountAsTheOwnerSpeaking() {
            ownerSays("去挖矿");
            model.last().callTools(tool("c1"));
            tools.finish("c1");

            assertFalse(eventsOf(LoopEvent.TurnStarted.class).get(1).ownerSpoke(), "她接自己的话:句界衔接");
        }

        @Test
        void goalFollowUpJoinsOnlyWhenTheRunWouldEnd() {
            ownerSays("挖 64 个铁");
            model.last().callTools(tool("c1"));
            goalContinues("还差 30 个");
            tools.finish("c1");

            List<ConvoState.Msg> atBoundary = model.last().request().messages();
            assertInstanceOf(ConvoState.Msg.Tool.class, atBoundary.get(atBoundary.size() - 1),
                    "工具结算的边界不接续跑:工具结果后面直接调模型");
            assertEquals(1, inbox.count(EventTypes.GOAL), "续跑还排着");

            model.last().say("先挖着");

            assertEquals(3, model.calls.size(), "本来要停时接上续跑");
            assertTrue(model.last().lastUser().contains("还差 30 个"));
            assertFalse(eventsOf(LoopEvent.TurnStarted.class).get(2).ownerSpoke(), "续跑不算主人开口");
            assertTrue(eventsOf(LoopEvent.RunEnded.class).isEmpty(), "同一次 run 里接着走");
        }

        @Test
        void aRunThatEndsReportsDone() {
            ownerSays("你好");
            model.last().say("你好呀");

            LoopEvent.RunEnded ended = eventsOf(LoopEvent.RunEnded.class).get(0);
            assertEquals(RunEnd.DONE, ended.end());
            assertNull(loop.status().phase());
        }

        @Test
        void stopClearsAQueuedGoalWhileBusy() {
            ownerSays("挖 64 个铁");
            model.last().callTools(tool("c1"));
            goalContinues("还差 30 个");
            worldEvent("挨打了", false);

            loop.halt(HaltReason.OWNER_STOP);

            assertEquals(0, inbox.count(EventTypes.GOAL), "排着的续跑是被取代的指令");
            assertEquals(1, inbox.count(EventTypes.TASK_FINISHED), "事实留着");
            
        }

        @Test
        void stopClearsAQueuedGoalWhileIdle() {
            host.external = true;   // 让续跑排着不被取走
            goalContinues("还差 30 个");

            loop.halt(HaltReason.OWNER_STOP);

            assertEquals(0, inbox.count(EventTypes.GOAL), "闲时按停止同样清");
        }
    }

    // ---- 旁听(捎带投递):听得见,但不为它调模型 ----

    @Nested
    class Overheard {

        @Test
        void overheardTalkNeverWakesHerWhileIdle() {
            host.level = EventQueue.MIN_LEVEL;
            events.clear();
            for (int i = 0; i < 50; i++) {
                overhears("[阿岚] 第" + i + "句");
            }
            host.now = T0 + EventQueue.maxWaitMsOf(host.level) * 100;
            for (int i = 0; i < 100; i++) {
                loop.tick();
            }

            assertTrue(model.calls.isEmpty(), "条数再多、躺再久也不开 run");
            assertTrue(events.isEmpty(), "不开 run 也不说话");
            assertEquals(50, inbox.size(), "都还躺着,等别的事叫醒她");
        }

        @Test
        void overheardTalkRidesAlongWhenTheOwnerWakesHer() {
            overhears("[阿岚] 我去东边");
            ownerSays("回来吃饭");

            String injected = model.last().lastUser();
            assertTrue(injected.contains("[阿岚] 我去东边") && injected.contains("<query day=\"0\" t=\"06:00\" from=\"player@000001 (Owner)\">回来吃饭</query>"),
                    "旁听到的话跟着这一轮进去");
            assertTrue(inbox.isEmpty(), "带走了,不在队里越攒越多");
        }

        @Test
        void overheardTalkJoinsTheNextCallAfterTheToolsSettle() {
            ownerSays("去挖矿");
            model.last().callTools(tool("c1"));
            overhears("[阿岚] 我在西边挖到铁了");
            assertEquals(1, model.calls.size(), "旁听不打断在跑的工具");

            tools.finish("c1");

            assertEquals(2, model.calls.size());
            List<ConvoState.Msg> sent = model.last().request().messages();
            assertInstanceOf(ConvoState.Msg.Tool.class, sent.get(sent.size() - 2));
            assertTrue(model.last().lastUser().contains("[阿岚] 我在西边挖到铁了"), "本来就要调模型,它捎带进去");
            assertTrue(inbox.isEmpty());
        }

        @Test
        void overheardTalkDoesNotKeepARunGoingWhenSheWouldStop() {
            ownerSays("你好");
            overhears("[阿岚] 小柚在跟主人说话");

            model.last().say("你好呀");

            assertEquals(1, model.calls.size(), "本来要停了:旁听不是再调一次的理由,否则同伴就能唤醒同伴");
            assertEquals(RunEnd.DONE, eventsOf(LoopEvent.RunEnded.class).get(0).end());
            assertEquals(1, inbox.count(EventTypes.TALK), "留着跟下一次调用走");

            ownerSays("刚才阿岚说什么");
            assertTrue(model.last().lastUser().contains("[阿岚] 小柚在跟主人说话"), "下一轮带上");
        }

        @Test
        void overheardTalkDoesNotReleaseAFailedHold() {
            ownerSays("挖矿");
            model.last().fail(NETWORK);
            model.last().fail(NETWORK);
            assertEquals(Hold.FAILED, loop.hold());

            overhears("[阿岚] 在吗");

            assertEquals(Hold.FAILED, loop.hold(), "发送方标了急也不算急件");
            assertEquals(2, model.calls.size());
        }
    }

    // ---- 切断 ----

    @Nested
    class Halting {

        @Test
        void stopMidStreamDropsLateCallbacksAndLeavesAValidNextRequest() {
            ownerSays("讲个故事");
            Call cut = model.last();
            cut.stream("从前有");
            assertEquals(1, eventsOf(LoopEvent.ModelDelta.class).size());

            loop.halt(HaltReason.OWNER_STOP);
            assertTrue(cut.cancel().isCancelled(), "在飞的调用被取消");
            int before = events.size();

            cut.stream("座山");
            cut.callTools(tool("late"));

            assertEquals(before, events.size(), "取消之后的回调不再进内核");
            assertTrue(tools.batch.isEmpty(), "迟到的回复不派工具");
            assertInstanceOf(ConvoState.Msg.Halt.class, lastMessage());
            assertEquals("interrupted by the owner", ((ConvoState.Msg.Halt) lastMessage()).reason());
            assertInstanceOf(RunEnd.Halted.class, eventsOf(LoopEvent.RunEnded.class).get(0).end());

            ownerSays("接着讲");
            List<ConvoState.Msg> wire = ProtocolView.forWire(model.last().request().messages());
            assertTrue(wire.stream().noneMatch(m -> m instanceof ConvoState.Msg.Halt));
            for (int i = 1; i < wire.size(); i++) {
                assertFalse(wire.get(i - 1) instanceof ConvoState.Msg.User && wire.get(i) instanceof ConvoState.Msg.User,
                        "没有相邻的 user");
            }
            String last = ((ConvoState.Msg.User) wire.get(wire.size() - 1)).content();
            assertTrue(last.contains("the previous turn was cut short: interrupted by the owner") && last.contains("接着讲"));
        }

        @Test
        void stopDuringToolsAbandonsOnlyThisBatchAndStopsTheBody() {
            ownerSays("去挖矿");
            model.last().callTools(tool("c1"), tool("c2"));
            ToolPort.Sink old = tools.sink;
            tools.finish("c1");

            loop.halt(HaltReason.OWNER_STOP);

            assertEquals(List.of(true), tools.cancels, "身体收到叫停");
            assertTrue(tools.parked.contains(FakeTools.EXTERNAL_CALL), "外接模型挂着的调用不受内脑打断影响");
            tools.finish(old, "c2", "{\"success\":true}");
            assertTrue(transcript.snapshot().stream().noneMatch(m -> m instanceof ConvoState.Msg.Tool t
                    && t.toolCallId().equals("c2")), "迟到的结果不进历史");

            ownerSays("算了");
            List<ConvoState.Msg> wire = ProtocolView.forWire(model.last().request().messages());
            ConvoState.Msg.Tool c2 = wire.stream().filter(m -> m instanceof ConvoState.Msg.Tool t
                    && t.toolCallId().equals("c2")).map(ConvoState.Msg.Tool.class::cast).findFirst().orElseThrow();
            assertTrue(c2.content().contains("interrupted by the owner"), "没结算的调用拿到带原因的结果");
        }

        @Test
        void stopWhileIdleStillStopsTheBody() {
            host.bodyTask = true;
            assertTrue(loop.status().busy());

            loop.halt(HaltReason.OWNER_STOP);

            assertEquals(List.of(true), tools.cancels, "闲着但身体有活:照样叫停");
            assertEquals(HaltReason.OWNER_STOP, eventsOf(LoopEvent.Halted.class).get(0).reason());
        }

        @Test
        void deathFreezesAndRespawnWakesWithEverythingQueued() {
            ownerSays("去挖矿");
            model.last().callTools(tool("c1"));

            loop.halt(HaltReason.DEATH, "掉进岩浆");

            assertEquals(List.of(false), tools.cancels, "死了不再叫停身体");
            assertEquals("you died (掉进岩浆)", ((ConvoState.Msg.Halt) lastMessage()).reason());
            assertEquals(Hold.DEAD, loop.hold());

            ownerSays("你怎么了");
            worldEvent("你刚才死了", true);
            assertEquals(1, model.calls.size(), "死着一轮不开");
            assertEquals(2, inbox.size(), "死着照收");

            loop.respawned();

            assertNull(loop.hold());
            assertEquals(2, model.calls.size());
            String injected = model.last().lastUser();
            assertTrue(injected.contains("你刚才死了") && injected.contains("你怎么了"));
        }

        @Test
        void disconnectKeepsGoalQueueAndLeavesNoHold() {
            ownerSays("挖 64 个铁");
            model.last().callTools(tool("c1"));
            goalContinues("还差 30 个");
            worldEvent("刮风了", false);

            loop.halt(HaltReason.DISCONNECT);

            assertEquals(List.of(false), tools.cancels, "身体还在服务器里跑,不叫停");
            assertNull(loop.hold(), "登出不置停牌");
            assertEquals(1, inbox.count(EventTypes.GOAL), "不清队列");
            assertEquals(1, inbox.count(EventTypes.TASK_FINISHED));
            
            assertEquals("the owner disconnected", ((ConvoState.Msg.Halt) lastMessage()).reason());

            worldEvent("task_finished", true);   // 离线补发的收尾

            assertEquals(2, model.calls.size(), "补发回来叫得醒她");
        }

        @Test
        void externalTakeoverVoidsTheInFlightTurn() {
            ownerSays("去挖矿");
            Call inFlight = model.last();

            host.external = true;
            loop.halt(HaltReason.EXTERNAL);

            assertTrue(inFlight.cancel().isCancelled());
            inFlight.callTools(tool("c1"));
            assertTrue(tools.batch.isEmpty(), "接管后在飞的回复不派工具");
            assertEquals(Hold.EXTERNAL, loop.hold());

            ownerSays("听得到吗");
            assertEquals(1, model.calls.size(), "外接驾驶时内脑不开 run");

            host.external = false;
            events.clear();
            loop.tick();
            assertEquals(List.of(new LoopEvent.HoldChanged(null, null)), eventsOf(LoopEvent.HoldChanged.class),
                    "交还报一次停牌变化");
            assertEquals(2, model.calls.size(), "外接期间攒的话按熟度处理");
        }

        @Test
        void whileTheOwnerIsAwayTheInputIsKeptAndNoRunStartsUntilHeIsBack() {
            host.away = true;
            ownerSays("去挖矿");
            worldEvent("矿挖完了", true);

            assertEquals(Hold.AWAY, loop.hold());
            assertEquals(0, model.calls.size(), "主人不在,内脑待命");
            assertEquals(2, inbox.size(), "话与事件照收");

            host.away = false;
            loop.tick();

            assertNull(loop.hold());
            assertEquals(1, model.calls.size(), "他回来,攒着的一起处理");
        }

        @Test
        void aRoundIsSettledOnlyWhenNothingIsRunningAndNothingIsAboutToStart() {
            assertTrue(loop.settled(), "什么都没发生:闲着");

            ownerSays("在吗");
            assertFalse(loop.settled(), "请求在飞");

            model.last().say("在");
            assertTrue(loop.settled(), "回话收场了");

            host.away = true;
            ownerSays("还在吗");
            assertTrue(loop.settled(), "待命时开不了 run,不会动:不算没做完");
        }

        @Test
        void awayNeverReleasesByItselfSoOnlyThePresenceOfTheOwnerEndsIt() {
            host.away = true;
            ownerSays("在吗");
            loop.respawned();
            loop.bindingChanged();

            assertEquals(Hold.AWAY, loop.hold(), "停牌是现算的,解除只看主人回没回来");
            assertEquals(0, model.calls.size());
        }

        @Test
        void externalTakeoverVoidsAnInFlightCompaction() {
            memory.due = true;
            ownerSays("去挖矿");
            Call compaction = model.last();
            assertEquals(Phase.COMPACT, loop.status().phase());

            host.external = true;
            loop.halt(HaltReason.EXTERNAL);
            compaction.say("<summary>摘要</summary>");

            assertEquals(0, memory.applied, "接管后在飞的压缩不换历史");
            assertFalse(transcript.snapshot().stream().anyMatch(m -> m instanceof ConvoState.Msg.Halt),
                    "整理被切断时对话没断,不记切断点");
        }

        @Test
        void disposeHaltsTheInFlightRunSoNothingWritesAfterIt() {
            ownerSays("去挖矿");
            Call inFlight = model.last();
            inFlight.callTools(tool("c1"));
            ToolPort.Sink old = tools.sink;
            worldEvent("刮风了", false);

            loop.halt(HaltReason.DISPOSE);
            int historySize = transcript.snapshot().size();

            tools.finish(old, "c1", "{\"success\":true}");
            inFlight.say("迟到的回复");

            assertEquals(historySize, transcript.snapshot().size(), "清表之后旧循环不再往历史里写");
            assertEquals(List.of(false), tools.cancels, "不叫停身体");
            assertEquals(1, inbox.count(EventTypes.TASK_FINISHED), "不清队列");
        }

        @Test
        void haltReleasesTheExternalCallItVoids() {
            List<String> replies = new ArrayList<>();
            assertTrue(loop.runAside(tool("ext-9"), replies::add), "内核闲着:外接借的调用收得下");

            loop.halt(HaltReason.DEATH, "掉进岩浆");

            assertEquals(1, replies.size(), "作废也要回答等它的那个外接大脑");
            assertTrue(ToolOutcome.failed(replies.get(0)), "回的是失败");
            assertTrue(loop.runAside(tool("ext-10"), replies::add), "放开之后,下一次外接调用还收得下");
        }
    }

    // ---- 失败与重试 ----

    @Nested
    class Failures {

        @Test
        void aFailedCallIsRetriedOnceThenHolds() {
            ownerSays("挖矿");
            model.last().fail(NETWORK);

            assertEquals(2, model.calls.size(), "重试一次");
            assertEquals(2, model.turnRequests, "重试重新组装请求,走的是同一个 startRun");
            assertInstanceOf(RunEnd.Failed.class, eventsOf(LoopEvent.RunEnded.class).get(0).end());
            assertEquals(2, eventsOf(LoopEvent.RunStarted.class).size());
            assertTrue(eventsOf(LoopEvent.TurnStarted.class).get(1).ownerSpoke(), "重试时主人的话同样还没回");
            assertTrue(transcript.snapshot().stream().noneMatch(m -> m instanceof ConvoState.Msg.Assistant),
                    "失败的回应不进历史");
            ConvoState.Msg.Halt cut = (ConvoState.Msg.Halt) lastMessage();
            assertEquals("this turn did not reach the model (cannot connect)", cut.reason(), "给模型的那句");
            assertEquals(Cause.NETWORK, cut.code(), "给界面的是结构化原因,不是翻好的话");
            assertTrue(eventsOf(LoopEvent.TurnFailed.class).isEmpty(), "重试前不打扰主人");

            model.last().fail(NETWORK);

            assertEquals(2, model.calls.size(), "一条链只重试一次");
            assertEquals(List.of(new LoopEvent.TurnFailed(NETWORK)), eventsOf(LoopEvent.TurnFailed.class));
            assertEquals(Hold.FAILED, loop.hold());
        }

        /** 余额用完不是一时的故障:不重开 run,当场告诉主人。 */
        @Test
        void anAccountOutOfMoneyIsNotRetried() {
            Cause broke = Cause.llm(Cause.QUOTA_EXHAUSTED, 402, "api.deepseek.com", "Insufficient Balance");
            ownerSays("挖矿");

            model.last().fail(broke);

            assertEquals(1, model.calls.size(), "不重试");
            assertEquals(List.of(new LoopEvent.TurnFailed(broke)), eventsOf(LoopEvent.TurnFailed.class));
            assertEquals(Hold.FAILED, loop.hold());
        }

        private static final Cause OVERFLOW = Cause.llm(Cause.CONTEXT_OVERFLOW, 400, "api.example", "prompt is too long");

        /** 服务商说上下文超长:整理一次、原样重试一次;重试成功就和平常一样。 */
        @Test
        void aContextOverflowCompactsOnceAndRetries() {
            ownerSays("挖矿");

            model.last().fail(OVERFLOW);

            assertEquals(List.of(true), memory.compactions, "超长了先整理");
            assertEquals(Phase.COMPACT, loop.status().phase());
            assertTrue(eventsOf(LoopEvent.TurnFailed.class).isEmpty(), "还在恢复,不打扰主人");
            model.last().say("摘要");
            assertEquals(3, model.calls.size(), "压完重试同一轮");
            assertEquals(1, eventsOf(LoopEvent.RunStarted.class).size(), "不另开 run");
            model.last().say("挖好了");
            assertTrue(eventsOf(LoopEvent.TurnFailed.class).isEmpty());
            assertNull(loop.hold());
        }

        /** 整理过重试了仍然超长:停下如实告诉主人,不再整理、不再重试、不再循环。 */
        @Test
        void aSecondOverflowStopsAndSaysSo() {
            ownerSays("挖矿");
            model.last().fail(OVERFLOW);
            model.last().say("摘要");

            model.last().fail(OVERFLOW);

            assertEquals(List.of(new LoopEvent.TurnFailed(OVERFLOW)), eventsOf(LoopEvent.TurnFailed.class));
            assertEquals(3, model.calls.size(), "不再重试");
            assertEquals(List.of(true), memory.compactions, "不再整理");
            assertEquals(Hold.FAILED, loop.hold());
        }

        /** 模型回过话,下一次超长又有一次整理重试的机会:一次回复清掉"已经试过"。 */
        @Test
        void anAnswerRestoresTheOverflowRecovery() {
            ownerSays("挖矿");
            model.last().fail(OVERFLOW);
            model.last().say("摘要");
            model.last().callTools(new LlmToolCall("c1", "Lua", "{}"));
            tools.finish("c1");

            model.last().fail(OVERFLOW);

            assertEquals(List.of(true, true), memory.compactions, "这一次又整理了一次");
            assertTrue(eventsOf(LoopEvent.TurnFailed.class).isEmpty());
        }

        @Test
        void theRetryPassesTheEndpointCheck() {
            ownerSays("挖矿");
            model.unavailable = UNBOUND;

            model.last().fail(NETWORK);

            assertEquals(1, model.calls.size());
            assertEquals(Hold.BLOCKED, loop.hold(), "重试同样过端点检查");
        }

        @Test
        void theRetryPassesTheCompactionCheck() {
            ownerSays("挖矿");
            memory.due = true;

            model.last().fail(NETWORK);

            assertEquals(List.of(true), memory.compactions, "重试同样先看自动压缩");
            model.last().say("<summary>摘要</summary>");
            assertEquals(3, model.calls.size(), "压完接着重试");
        }

        @Test
        void anAnsweredCallGivesTheChainAFreshRetry() {
            ownerSays("挖矿");
            model.last().fail(NETWORK);
            model.last().callTools(tool("c1"));
            tools.finish("c1");
            model.last().fail(NETWORK);

            assertEquals(4, model.calls.size(), "回过话之后再失败,又有一次重试");
            assertNull(loop.hold());
        }

        @Test
        void sayingNothingToTheOwnerEndsTheRunWithoutAFailure() {
            ownerSays("挖矿");
            model.last().say("");

            assertEquals(1, model.calls.size());
            assertEquals(RunEnd.DONE, eventsOf(LoopEvent.RunEnded.class).get(0).end());
            assertTrue(eventsOf(LoopEvent.TurnFailed.class).isEmpty());
            assertNull(loop.hold());
            assertInstanceOf(ConvoState.Msg.User.class, lastMessage(), "空的回复不进历史,也没有切断点");
        }

        @Test
        void sayingNothingAfterHerOwnToolResultsEndsTheRun() {
            ownerSays("挖矿");
            model.last().callTools(tool("c1"));
            tools.finish("c1");
            model.last().say("");

            assertEquals(RunEnd.DONE, eventsOf(LoopEvent.RunEnded.class).get(0).end());
            assertNull(loop.hold());
            assertInstanceOf(ConvoState.Msg.Tool.class, lastMessage());
        }

        @Test
        void replyingWithJustThePassWordIsSayingNothing() {
            worldEvent("刮风了", true);
            Call call = model.last();
            call.stream("PA");
            call.stream("SS");
            call.say("PASS");

            assertTrue(eventsOf(LoopEvent.ModelDelta.class).isEmpty(), "还可能是那个词的时候先扣着,不往外放");
            assertTrue(eventsOf(LoopEvent.AssistantMessage.class).isEmpty(), "没有一句她说的话");
            assertEquals(RunEnd.DONE, eventsOf(LoopEvent.RunEnded.class).get(0).end());
            assertInstanceOf(ConvoState.Msg.User.class, lastMessage(), "那个词不进历史");
        }

        @Test
        void aReplyThatOnlyStartsLikeThePassWordIsSaidInFull() {
            ownerSays("挖矿");
            Call call = model.last();
            call.stream("(p");
            call.stream("lease wait) I am");
            call.say("(please wait) I am on it.");

            assertEquals(List.of("(please wait) I am"), eventsOf(LoopEvent.ModelDelta.class).stream().map(LoopEvent.ModelDelta::content).toList(),
                    "看出不是那个词,扣着的连同新来的一起放出去");
            assertEquals(1, eventsOf(LoopEvent.AssistantMessage.class).size());
        }

        @Test
        void urgentInputQueuedDuringTheFailureMeansNoHold() {
            ownerSays("挖矿");
            model.last().fail(NETWORK);
            ownerSays("还在吗");   // 重试在飞时主人又开口

            model.last().fail(NETWORK);

            assertEquals(1, eventsOf(LoopEvent.TurnFailed.class).size());
            assertNull(loop.hold(), "排着急件时不停牌");
            assertEquals(3, model.calls.size(), "排着的话接着开 run");
            assertTrue(model.last().lastUser().contains("还在吗"));
        }
    }

    // ---- 压缩 ----

    @Nested
    class EndpointGate {

        @Test
        void blockedCarriesItsReasonUntilTheBindingIsFixed() {
            model.unavailable = UNBOUND;
            ownerSays("在吗");

            assertEquals(Hold.BLOCKED, loop.hold());
            assertEquals(UNBOUND, loop.status().holdReason(), "界面从快照里读得到为什么不动");
            assertTrue(model.calls.isEmpty());

            model.unavailable = null;
            loop.bindingChanged();

            assertNull(loop.status().holdReason());
            assertEquals(1, model.calls.size(), "排着的那句话接着走");
        }

        @Test
        void aQueuedCompactionWaitsForTheEndpointInsteadOfFailing() {
            model.unavailable = UNBOUND;
            control(EventTypes.COMPACT);

            assertTrue(model.calls.isEmpty(), "整理要发请求,端点不可用就不发");
            assertEquals(Hold.BLOCKED, loop.hold());
            assertEquals(1, inbox.size(), "条目留在队首");
            int announced = eventsOf(LoopEvent.HoldChanged.class).size();
            loop.tick();
            loop.tick();
            assertEquals(announced, eventsOf(LoopEvent.HoldChanged.class).size(), "停牌期间每 tick 推进也不重复报");

            model.unavailable = null;
            loop.bindingChanged();

            assertEquals(1, model.calls.size(), "绑定改好了,按过的整理自己接着走");
            assertEquals(Phase.COMPACT, loop.status().phase());
        }

        @Test
        void clearingNeedsNoModelSoItHappensEvenWhenBlocked() {
            model.unavailable = UNBOUND;
            transcript.addUser("旧话");
            control(EventTypes.CLEAR);

            assertEquals(1, memory.clears);
            assertTrue(inbox.isEmpty());
        }
    }

    @Nested
    class Consult {

        @Test
        void aSideCallReportsItsUsageButStartsNoRun() {
            List<ModelOutcome> outcomes = new ArrayList<>();
            loop.consult(LoopEvent.Purpose.GOAL, new ModelRequest(List.of(), List.of(), "judge"),
                    new CancelToken(), outcomes::add);

            assertNull(loop.status().phase(), "旁路调用不占内核");
            assertTrue(eventsOf(LoopEvent.RunStarted.class).isEmpty());
            Usage used = new Usage(10, 2, 0, 0);
            model.last().onDone().accept(new ModelOutcome.Answered(new AssistantTurn("met", List.of(), null), used));

            List<LoopEvent.ModelUsed> usage = eventsOf(LoopEvent.ModelUsed.class);
            assertEquals(1, usage.size(), "用量照样进账");
            assertEquals(LoopEvent.Purpose.GOAL, usage.get(0).purpose());
            assertEquals(used, usage.get(0).usage());
            assertInstanceOf(ModelOutcome.Answered.class, outcomes.get(0));
            assertTrue(transcript.snapshot().isEmpty(), "不进历史");
        }

        @Test
        void anUnusableEndpointFailsWithoutCallingTheModel() {
            model.unavailable = UNBOUND;
            List<ModelOutcome> outcomes = new ArrayList<>();
            loop.consult(LoopEvent.Purpose.GOAL, new ModelRequest(List.of(), List.of(), "judge"),
                    new CancelToken(), outcomes::add);

            assertTrue(model.calls.isEmpty());
            assertEquals(UNBOUND, assertInstanceOf(ModelOutcome.Failed.class, outcomes.get(0)).cause());
            assertNull(loop.hold(), "旁路调用不进停牌");
        }
    }

    @Nested
    class Compaction {

        @Test
        void autoCompactionHappensBeforeInjectionAndKeepsTheOwnersWordsVerbatim() {
            transcript.addUser("<query>很久以前的话</query>");
            transcript.addAssistant(new AssistantTurn("很久以前的回答", List.of(), null));
            memory.due = true;

            ownerSays("挖三个铁,放进左边的箱子");

            assertTrue(memory.historyAtSplit.stream().noneMatch(m -> m instanceof ConvoState.Msg.User u
                    && u.content().contains("挖三个铁")), "切分时主人刚说的话还没进历史");
            assertEquals(1, model.calls.size(), "先发的是压缩");

            model.last().say("之前聊过天");

            assertEquals(2, model.calls.size());
            List<ConvoState.Msg> sent = model.last().request().messages();
            assertEquals("[摘要] 之前聊过天", ((ConvoState.Msg.User) sent.get(0)).content());
            assertTrue(model.last().lastUser().contains("<query day=\"0\" t=\"06:00\" from=\"player@000001 (Owner)\">挖三个铁,放进左边的箱子</query>"), "逐字保留");
            assertEquals(List.of(LoopEvent.Boundary.COMPACT), eventsOf(LoopEvent.TranscriptBoundary.class).stream()
                    .map(LoopEvent.TranscriptBoundary::kind).toList());
        }

        @Test
        void aFailedAutoCompactionLetsTheTurnGoOnUncompacted() {
            memory.due = true;
            ownerSays("挖矿");

            model.last().fail(NETWORK);

            assertEquals(List.of("cannot connect"), memory.failures);
            assertEquals(2, model.calls.size(), "历史不动,照原样调模型");
            assertTrue(model.last().lastUser().contains("挖矿"));
        }

        @Test
        void usageIsReportedForTurnsAndCompactions() {
            memory.due = true;
            ownerSays("挖矿");
            model.last().say("<summary>摘要</summary>");
            model.last().say("好");

            assertEquals(List.of(LoopEvent.Purpose.COMPACT, LoopEvent.Purpose.TURN),
                    eventsOf(LoopEvent.ModelUsed.class).stream().map(LoopEvent.ModelUsed::purpose).toList());
        }

        @Test
        void throwingManualCompactionDoesNotFreezeTheLoop() {
            int[] attempts = new int[1];
            MemoryPort broken = new MemoryPort() {
                @Override
                public boolean compactionDue() {
                    return false;
                }

                @Override
                public java.util.Optional<Compaction> compaction(boolean auto, String focus) {
                    attempts[0]++;
                    throw new IllegalStateException("split failed");
                }

                @Override
                public void clear() {
                }
            };
            EventQueue queue = new EventQueue();
            AgentLoop resilient = new AgentLoop("resilient", model, tools, transcript, queue, broken, host);
            host.arrival = resilient::arrived;
            resilient.produce(List.of(new EventQueue.Entry(EventTypes.COMPACT, EventTypes.COMPACT, 0, false)));

            assertEquals(1, attempts[0]);
            assertNull(resilient.status().phase());
            assertTrue(resilient.settled());

            resilient.produce(List.of(new EventQueue.Entry(EventTypes.QUERY,
                    EventQueue.query("还能用吗", 0L, "player@000001 (Owner)"), 0, false)));
            assertEquals(1, model.calls.size());
            assertTrue(model.last().lastUser().contains("还能用吗"));
        }

        @Test
        void throwingAutoCompactionContinuesWithoutFreezingOrLooping() {
            int[] attempts = new int[1];
            MemoryPort broken = new MemoryPort() {
                @Override
                public boolean compactionDue() {
                    return true;
                }

                @Override
                public java.util.Optional<Compaction> compaction(boolean auto, String focus) {
                    attempts[0]++;
                    throw new IllegalStateException("auto split failed");
                }

                @Override
                public void clear() {
                }
            };
            EventQueue queue = new EventQueue();
            AgentLoop resilient = new AgentLoop("resilient", model, tools, transcript, queue, broken, host);
            host.arrival = resilient::arrived;
            resilient.produce(List.of(new EventQueue.Entry(EventTypes.QUERY,
                    EventQueue.query("继续跑", 0L, "player@000001 (Owner)"), 0, false)));

            assertEquals(1, attempts[0]);
            assertEquals(1, model.calls.size());
            assertTrue(model.last().lastUser().contains("继续跑"));
            model.last().say("好");
            assertNull(resilient.status().phase());
            assertTrue(resilient.settled());
        }

        @Test
        void throwingOverflowRecoveryCompactionRetriesOnceWithoutLooping() {
            int[] attempts = new int[1];
            MemoryPort broken = new MemoryPort() {
                @Override
                public boolean compactionDue() {
                    return true;
                }

                @Override
                public java.util.Optional<Compaction> compaction(boolean auto, String focus) {
                    attempts[0]++;
                    throw new IllegalStateException("overflow split failed");
                }

                @Override
                public void clear() {
                }
            };
            EventQueue queue = new EventQueue();
            AgentLoop resilient = new AgentLoop("resilient", model, tools, transcript, queue, broken, host);
            host.arrival = resilient::arrived;
            resilient.produce(List.of(new EventQueue.Entry(EventTypes.QUERY,
                    EventQueue.query("挖矿", 0L, "player@000001 (Owner)"), 0, false)));
            assertEquals(1, model.calls.size());

            model.last().fail(Cause.llm(Cause.CONTEXT_OVERFLOW, 400, "api.example", "prompt is too long"));

            assertEquals(2, attempts[0]);
            assertEquals(2, model.calls.size());
            model.last().say("恢复了");
            assertNull(resilient.status().phase());
            assertTrue(resilient.settled());
        }
    }

    @Test
    void statusReadsFromOnePlace() {
        LoopStatus idle = loop.status();
        assertFalse(idle.busy());
        assertFalse(idle.canInterrupt());

        host.external = true;
        ownerSays("你好");
        LoopStatus queued = loop.status();
        assertEquals(Hold.EXTERNAL, queued.hold());
        assertEquals(List.of("<query day=\"0\" t=\"06:00\" from=\"player@000001 (Owner)\">你好</query>"), queued.queuedPreview().stream().map(EventQueue.Preview::text).toList());
        assertTrue(queued.queuedPreview().get(0).seq() > 0, "排着的条目有编号");
        assertTrue(queued.canInterrupt(), "排着主人的话:停止键可按");
        assertFalse(queued.busy());

        host.bodyTask = true;
        assertTrue(loop.status().busy());
        assertEquals(new LoopStatus.Doing("numen_minecraft.activity.dig", List.of("64")), loop.status().activity());
    }

    @Test
    void aQueuedFactGivesTheStopKeyNothingToStop() {
        loop.produce(List.of(new EventQueue.Entry(EventTypes.REFLEX, "<event kind=\"reflex\">fought</event>", 0, false)));
        LoopStatus told = loop.status();
        assertEquals(List.of(EventTypes.REFLEX), told.queuedPreview().stream().map(EventQueue.Preview::type).toList());
        assertFalse(told.busy());
        assertFalse(told.canInterrupt(), "排着的只有发生过的事:按了停止也清不掉");
    }

    /** 一次 run 的第几次模型调用,由内核自己数;换 run 才从 1 重来。 */
    @Nested
    class TurnCoordinates {

        @Test
        void theModelIsAskedWithTheRunAndItsTurnNumber() {
            ownerSays("过来");

            assertEquals(1L, model.lastRunId);
            assertEquals(1, model.lastTurnNo, "开 run 的第一轮是 1");
        }

        @Test
        void theTurnNumberOnlyGoesUpWithinARun() {
            ownerSays("挖铁");
            model.last().callTools(new LlmToolCall("c1", "mine", "{}"));
            tools.finish("c1");
            model.last().say("挖完了");

            assertEquals(List.of(1, 2), model.turnNos, "一轮工具往返算两轮");
        }

        @Test
        void aNewRunStartsCountingAgain() {
            ownerSays("第一件事");
            model.last().say("好");
            ownerSays("第二件事");

            assertEquals(List.of(1, 1), model.turnNos, "换 run 就是新的坐标");
            assertEquals(2L, model.lastRunId);
        }
    }
}
