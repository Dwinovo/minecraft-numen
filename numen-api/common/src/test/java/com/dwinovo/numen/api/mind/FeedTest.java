package com.dwinovo.numen.api.mind;

import com.dwinovo.numen.api.agent.inbox.EventQueue;
import com.dwinovo.numen.api.agent.llm.ConvoState;
import com.dwinovo.numen.api.agent.loop.Cause;
import com.dwinovo.numen.api.agent.loop.Hold;
import com.dwinovo.numen.api.agent.loop.LoopStatus;
import com.dwinovo.numen.api.agent.loop.Phase;
import com.dwinovo.numen.api.agent.provider.AssistantTurn;
import com.dwinovo.numen.api.agent.provider.LlmToolCall;
import com.dwinovo.numen.api.agent.provider.Usage;
import com.dwinovo.numen.api.library.EntryId;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** 线上的样子读回来和写出去的一样;读不懂的一条跳过,不拖垮整包。 */
class FeedTest {

    private static final CompanionState STATE = new CompanionState(Phase.MODEL, Hold.BLOCKED,
            Cause.of(Cause.NO_KEY, "我的档案"), true, new LoopStatus.Doing("plugin.activity.dig", List.of("64")), 0.5,
            List.of(new EventQueue.Preview(1L, "query", "<query>去挖矿</query>")), "numen.loop.compacting", null,
            goal(), 1200, new Usage(1, 2, 3, 4), new Usage(5, 6, 7, 8), 9000, 2, 41, 128000,
            Map.of(Slot.PERSONA, EntryId.mine("p1"), Slot.PROVIDER, EntryId.mine("prov1"),
                    Slot.VOICE, new EntryId("numen", "v1")),
            Map.of(Mount.SKILLS, List.of(new EntryId("minecraft", "the-end"), EntryId.mine("钓鱼"))),
            ChatName.COMPANION, "s1", List.of("call_1", "call_2"), 17,
            com.dwinovo.numen.api.mind.TurnOrigin.message("Mining crew", "Alex"));

    private static JsonObject goal() {
        JsonObject o = new JsonObject();
        o.addProperty("objective", "挖 64 个铁");
        return o;
    }

    @Test
    void theWholeStateSurvivesTheWire() {
        assertEquals(STATE, CompanionState.fromJson(JsonParser.parseString(STATE.toJson().toString()).getAsJsonObject()));
    }

    @Test
    void anIdleCompanionWithNothingBoundSurvivesToo() {
        CompanionState idle = new CompanionState(null, null, null, false, null, 0.0, List.of(), null, null, null, 0,
                Usage.ZERO, Usage.ZERO, 0, 0, 0, 0, Map.of(), Map.of(), ChatName.PERSONA, null, List.of(), 0, null);

        assertEquals(idle, CompanionState.fromJson(JsonParser.parseString(idle.toJson().toString()).getAsJsonObject()));
    }

    @Test
    void everyEventSurvivesTheWireInOrder() {
        List<Feed> events = List.of(new Feed.TurnStart(true), new Feed.Delta("你", "想"), new Feed.Replied("你好", true),
                new Feed.TurnCut(), new Feed.Halted(), new Feed.Failed(Cause.of(Cause.NETWORK)),
                new Feed.Blocked(Cause.of(Cause.UNBOUND)),
                new Feed.Pending(List.of(new EventQueue.Preview(2L, "compact", "numen.loop.compact"))),
                new Feed.Status(STATE));

        List<Feed> back = Feed.listFromJson(JsonParser.parseString(Feed.toJson(events).toString()).getAsJsonArray());

        assertEquals(events, back);
    }

    @Test
    void anEventKindFromANewerServerIsSkippedAndTheRestStillRead() {
        var array = new com.google.gson.JsonArray();
        array.add(new Feed.Halted().toJson());
        JsonObject unknown = new JsonObject();
        unknown.addProperty("kind", "from_the_future");
        array.add(unknown);
        array.add(new Feed.TurnCut().toJson());

        assertEquals(List.of(new Feed.Halted(), new Feed.TurnCut()), Feed.listFromJson(array));
    }
}
