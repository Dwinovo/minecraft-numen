package com.dwinovo.numen.api.agent.goal;

import com.dwinovo.numen.api.agent.inbox.EventQueue;
import com.dwinovo.numen.api.agent.inbox.EventTypes;
import com.dwinovo.numen.api.agent.llm.ConvoState;
import com.dwinovo.numen.api.agent.loop.HaltReason;
import com.dwinovo.numen.api.agent.loop.LoopEvent;
import com.dwinovo.numen.api.agent.loop.LoopHarness;
import com.dwinovo.numen.api.agent.loop.ModelOutcome;
import com.dwinovo.numen.api.agent.provider.AssistantTurn;
import com.dwinovo.numen.api.agent.provider.Usage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 长期目标挂在一个真的循环内核上:一次 run 说完才评估,评估不是 run,没做完就接着推一条续跑,
 * 做完或主人收工就清掉,主人按停止不清。
 */
class GoalStewardTest extends LoopHarness {

    private boolean bodyBusy;
    private GoalSteward goals;

    @BeforeEach
    void setUpGoals() {
        goals = new GoalSteward("test", loop, transcript, inbox, () -> "<runtime_state/>", () -> bodyBusy);
        loop.subscribe(goals::on);
    }

    /** 主人定了目标,她答了一句——一次 run 就这么说完了。 */
    private GoalState goalSetAndFirstRunDone(String objective) {
        GoalState goal = GoalState.of(objective, T0);
        assertTrue(goals.set(goal), "活着、没被外接驾驶:当场交给她");
        loop.produce(List.of(new EventQueue.Entry(EventTypes.QUERY, EventQueue.query("/goal " + objective, 0L, "player@000001 (Owner)"), 0, false),
                new EventQueue.Entry(EventTypes.GOAL_DIRECTIVE, GoalPrompts.directive(objective), 0, false)));
        model.last().say("好,这就去");
        return goal;
    }

    private boolean isEvaluation(Call call) {
        return GoalPrompts.evaluatorSystem().equals(call.request().systemPrompt());
    }

    private void verdict(String line) {
        model.last().onDone().accept(new ModelOutcome.Answered(new AssistantTurn(line, List.of(), null),
                new Usage(100, 20, 0, 0)));
    }

    @Test
    void aFinishedRunIsJudgedByASeparateCallThatIsNotARun() {
        goalSetAndFirstRunDone("挖 64 个铁");

        assertTrue(isEvaluation(model.last()), "说完之后另开一次调用来判");
        assertTrue(model.last().request().tools().isEmpty(), "判的人不带工具");
        assertNull(loop.status().phase(), "评估不占内核");
        assertTrue(model.last().lastUser().contains("挖 64 个铁"));
    }

    @Test
    void notMetYetPushesAContinuationThatStartsTheNextRun() {
        GoalState goal = goalSetAndFirstRunDone("挖 64 个铁");
        int callsBefore = model.calls.size();

        verdict(GoalPrompts.NOT_MET + ": 背包里只有 20 个铁");

        assertEquals(callsBefore + 1, model.calls.size(), "续跑是急件,当场开下一次 run");
        assertFalse(isEvaluation(model.last()));
        assertTrue(model.last().lastUser().contains("背包里只有 20 个铁"), "只补评估器那句还差什么");
        assertEquals(2, goal.turnsExecuted());
        assertEquals(new ConvoState.Msg.User("Stop hook feedback:\n[挖 64 个铁]: 背包里只有 20 个铁", true),
                transcript.snapshot().get(transcript.snapshot().size() - 1), "评估员的话是元信息的 user 行");
        assertEquals("背包里只有 20 个铁", attached.get(attached.size() - 1).get("reason").getAsString());
        assertFalse(attached.get(attached.size() - 1).get("met").getAsBoolean());
    }

    @Test
    void metEndsTheGoalQuietly() {
        goalSetAndFirstRunDone("挖 64 个铁");
        int callsBefore = model.calls.size();

        verdict(GoalPrompts.MET + ": 背包里有 64 个铁锭");

        assertNull(goals.goal());
        assertTrue(attached.get(attached.size() - 1).get("met").getAsBoolean(), "判定那一行就是做完了");
        assertEquals(2, attached.size(), "设定一条、判定一条,清除不再多写");
        assertEquals(callsBefore, model.calls.size(), "收工不再开 run");
    }

    @Test
    void theJudgeWaitsWhileTheBodyIsStillWorking() {
        bodyBusy = true;
        goalSetAndFirstRunDone("挖 64 个铁");

        assertFalse(isEvaluation(model.last()), "身体还在挖:每个往返问一次挖完没有只是烧 token");
    }

    @Test
    void theJudgeWaitsWhenSomethingElseIsQueued() {
        GoalState goal = GoalState.of("挖 64 个铁", T0);
        goals.set(goal);
        loop.produce(List.of(new EventQueue.Entry(EventTypes.QUERY, "<query>先过来</query>", 0, false)));
        control(EventTypes.COMPACT);   // run 里主人按了整理:它排在队首,这次 run 说完就走
        loop.produce(List.of(new EventQueue.Entry(EventTypes.QUERY, "<query>整理完再说这句</query>", 0, false)));
        model.last().say("来了");

        assertFalse(model.calls.stream().anyMatch(this::isEvaluation),
                "队里还排着要她回应的话,那本来就会开起下一次 run,做完再判");
        assertEquals(com.dwinovo.numen.api.agent.loop.Phase.COMPACT, loop.status().phase());
    }

    @Test
    void aQueuedControlEntryDoesNotStallTheGoal() {
        GoalState goal = GoalState.of("挖 64 个铁", T0);
        goals.set(goal);
        loop.produce(List.of(new EventQueue.Entry(EventTypes.QUERY, "<query>先过来</query>", 0, false)));
        control(EventTypes.COMPACT);
        model.last().say("来了");

        Call judging = model.calls.stream().filter(this::isEvaluation).findFirst()
                .orElseThrow(() -> new AssertionError("整理执行完不会开 run,等它就是让目标停在这儿"));
        Call compaction = model.last();
        assertEquals(com.dwinovo.numen.api.agent.loop.Phase.COMPACT, loop.status().phase());

        judging.onDone().accept(new ModelOutcome.Answered(new AssistantTurn(
                GoalPrompts.NOT_MET + ": 背包里只有 20 个铁", List.of(), null), new Usage(100, 20, 0, 0)));
        assertEquals(com.dwinovo.numen.api.agent.loop.Phase.COMPACT, loop.status().phase(), "续跑排着,等整理落地");

        compaction.say("<summary>之前挖了矿</summary>");

        assertEquals(com.dwinovo.numen.api.agent.loop.Phase.MODEL, loop.status().phase(), "整理落地后续跑接上");
        assertTrue(model.last().lastUser().contains("背包里只有 20 个铁"));
    }

    @Test
    void overheardTalkQueuedAtTheEndDoesNotStallTheGoal() {
        GoalState goal = GoalState.of("挖 64 个铁", T0);
        goals.set(goal);
        loop.produce(List.of(new EventQueue.Entry(EventTypes.QUERY, "<query>/goal 挖 64 个铁</query>", 0, false)));
        overhears("[阿岚] 我去东边");   // 她最后那次调模型期间,同伴在群里说了一句
        model.last().say("好,这就去");

        assertTrue(isEvaluation(model.last()), "旁听开不起 run,等它就是让目标停在这儿");

        verdict(GoalPrompts.NOT_MET + ": 背包里只有 20 个铁");

        String injected = model.last().request().messages().stream()
                .map(m -> m instanceof ConvoState.Msg.User u ? u.content() : "").reduce("", (a, b) -> a + "\n" + b);
        assertTrue(injected.contains("背包里只有 20 个铁") && injected.contains("[阿岚] 我去东边"),
                "续跑那一轮把旁听捎带进去");
    }

    @Test
    void aNewRunVoidsTheJudgementInFlight() {
        goalSetAndFirstRunDone("挖 64 个铁");
        Call judging = model.last();

        loop.produce(List.of(new EventQueue.Entry(EventTypes.QUERY, "<query>等等</query>", 0, false)));

        assertTrue(judging.cancel().isCancelled(), "判的已经不是眼前的局面了");
    }

    @Test
    void stopDoesNotEndTheGoal() {
        goalSetAndFirstRunDone("挖 64 个铁");

        loop.halt(HaltReason.OWNER_STOP);

        assertEquals("挖 64 个铁", goals.goal().objective(), "照 Claude Code:打断不清目标,想收工说 /goal clear");
    }

    @Test
    void clearingTheContextLeavesTheGoalBehindInTheOldConversation() {
        goalSetAndFirstRunDone("挖 64 个铁");

        goals.on(new LoopEvent.TranscriptBoundary(LoopEvent.Boundary.CLEAR));

        assertNull(goals.goal(), "目标是旧会话里的行,新会话里没有它");
    }

    @Test
    void aGoalReadFromTheRecordIsPickedUpWithoutWritingARow() {
        goals.restore(GoalState.restored(new com.dwinovo.numen.api.agent.llm.Rows.Goal("挖 64 个铁", T0, 2, "还差 30 个")));

        assertEquals("挖 64 个铁", goals.goal().objective());
        assertTrue(attached.isEmpty(), "记录里本来就有");
    }

    @Test
    void clearingWritesTheClearingRowAndNothingContinues() {
        goalSetAndFirstRunDone("挖 64 个铁");
        goals.clear(null);

        assertNull(goals.goal());
        assertTrue(attached.get(attached.size() - 1).get("sentinel").getAsBoolean());
        assertTrue(attached.get(attached.size() - 1).get("met").getAsBoolean());
    }

    @Test
    void settingWritesTheSentinelRowWithTheCondition() {
        goalSetAndFirstRunDone("挖 64 个铁");

        assertEquals("goal_status", attached.get(0).get("type").getAsString());
        assertEquals("挖 64 个铁", attached.get(0).get("condition").getAsString());
        assertTrue(attached.get(0).get("sentinel").getAsBoolean());
        assertFalse(attached.get(0).get("met").getAsBoolean());
    }

    @Test
    void conversationUsageIsBilledToTheGoal() {
        GoalState goal = GoalState.of("挖 64 个铁", T0);
        goals.set(goal);

        goals.on(new LoopEvent.ModelUsed(new Usage(1000, 100, 0, 0), LoopEvent.Purpose.TURN));
        goals.on(new LoopEvent.ModelUsed(new Usage(9999, 999, 0, 0), LoopEvent.Purpose.COMPACT));

        assertEquals(1100, goal.tokensUsed(), "整理记忆不是为这个目标花的");
    }

    @Test
    void aGoalSetWhileDeadIsKeptButNotHandedOver() {
        loop.halt(HaltReason.DEATH);
        GoalState goal = GoalState.of("挖 64 个铁", T0);

        assertFalse(goals.set(goal), "死着的时候交出去也只会躺着");
        assertEquals(goal, goals.goal());
    }

    @Test
    void theJudgeReadsBackToTheGoalDirectiveAndNoFurther() {
        transcript.addUser("<query>很早以前的一句</query>");
        goalSetAndFirstRunDone("挖 64 个铁");

        String query = model.last().lastUser();
        assertTrue(query.contains("好,这就去"));
        assertFalse(query.contains("很早以前的一句"), "目标设定之前的事跟这个目标无关");
    }

    @Test
    void theDirectiveIsRecognisedByTheSameMarkThatWritesIt() {
        GoalState goal = GoalState.of("挖 64 个铁", T0);
        assertTrue(GoalPrompts.isDirective(GoalPrompts.directive(goal.objective())));
        assertFalse(GoalPrompts.isDirective(GoalPrompts.feedback(goal.objective(), "还差")));
        assertFalse(GoalPrompts.isDirective(new ConvoState.Msg.User("挖 64 个铁").content()));
    }

    private EventQueue.Entry resumeCommand() {
        return new EventQueue.Entry(EventTypes.QUERY, EventQueue.query("/goal resume", 0L, "player@000001 (Owner)"), 0, false);
    }

    @Test
    void pauseVoidsPendingJudgeAndOwnerCanResumeOnlyOnce() {
        GoalState goal = goalSetAndFirstRunDone("harvest");
        assertTrue(goals.pause());
        assertFalse(goals.pause());
        loop.halt(HaltReason.OWNER_STOP);
        int calls = model.calls.size();
        verdict(GoalPrompts.MET + ": stale judgement");
        assertTrue(goal.paused());
        assertEquals(calls, model.calls.size());
        assertTrue(goals.resume(resumeCommand()));
        assertFalse(goals.resume(resumeCommand()));
        assertFalse(goal.paused());
        assertNull(loop.hold());
        assertEquals(2, goal.turnsExecuted());
        assertEquals(calls + 1, model.calls.size());
        assertTrue(model.last().lastUser().contains("harvest"));
    }

    @Test
    void pausedCheckpointSurvivesReloadWithoutCountingControlRowsAsTurns() {
        var goal = goalSetAndFirstRunDone("build");
        goal.setLastReason("12 planks missing");
        goal.addTokens(710);
        assertTrue(goals.pause());
        goals.on(new LoopEvent.ModelUsed(new Usage(300, 1, 0, 0), LoopEvent.Purpose.TURN));
        assertEquals(710, goal.tokensUsed());
        var rows = attached.stream().map(fields -> {
            var row = new com.google.gson.JsonObject();
            row.add("attachment", fields);
            return row;
        }).toList();
        var restored = GoalState.restored(com.dwinovo.numen.api.agent.llm.Rows.goal(rows));
        assertTrue(GoalState.fromJson(restored.toJson()).paused());
        assertEquals(goal.tokensUsed(), restored.tokensUsed());
        assertEquals(1, restored.turnsExecuted());
        assertEquals("12 planks missing", restored.lastReason());
        goals.restore(restored);
        bodyBusy = true;
        assertFalse(goals.resume(resumeCommand()));
        assertTrue(restored.paused());
        bodyBusy = false;
        assertTrue(goals.resume(resumeCommand()));
        assertTrue(model.last().lastUser().contains("12 planks missing"));
    }
}
