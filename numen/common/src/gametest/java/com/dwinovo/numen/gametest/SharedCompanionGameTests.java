package com.dwinovo.numen.gametest;

import com.dwinovo.numen.api.brain.OwnerInput;
import com.dwinovo.numen.api.brain.OwnerInputs;
import com.dwinovo.numen.api.brain.Presence;
import com.dwinovo.numen.api.brain.Replies;
import com.dwinovo.numen.api.brain.SharedCompanions;
import com.dwinovo.numen.api.brain.Slot;
import com.dwinovo.numen.api.brain.Venue;
import com.dwinovo.numen.api.gametest.TestCleanup;
import com.dwinovo.numen.api.network.NumenPayload;
import com.dwinovo.numen.api.network.payload.FeedPayload;
import com.dwinovo.numen.api.network.payload.SharedReplyPayload;
import com.dwinovo.numen.api.network.payload.SharedRosterPayload;
import net.minecraft.gametest.framework.BeforeBatch;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** 两位玩家共用同一只同伴:授权、原有模型、回话对象、撤回与在飞私人回复隔离。 */
public class SharedCompanionGameTests {

    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_shared")
    public static void the_task_board_syncs_the_accepted_plan_but_keeps_the_owner_inbox_private(GameTestHelper helper) throws Exception {
        Rig rig = rig(helper); var id = rig.brain.companion.getUUID();
        SharedCompanions.setShared(rig.owner, id, true);
        var call = new com.dwinovo.numen.api.agent.provider.LlmToolCall("board-plan", "todo",
                "{\"items\":[\"[>] Gather wood\",\"[ ] Build shelter\"]}");
        rig.brain.mind.replies.add(new com.dwinovo.numen.api.agent.loop.ModelOutcome.Answered(
                new com.dwinovo.numen.api.agent.provider.AssistantTurn("", List.of(call), null),
                com.dwinovo.numen.api.agent.provider.Usage.ZERO));
        rig.brain.mind.say("Plan ready");
        rig.brain.rooms.say(rig.brain.rooms.of(id), "make a plan", Venue.PANEL);
        var ownerView = new com.google.gson.JsonObject[1];
        var guestView = new com.google.gson.JsonObject[1];
        boolean[] queued = {false};
        GameTestKit.succeedWhen(helper, () -> {
            for (var packet : GameTestKit.received(rig.owner))
                if (packet instanceof com.dwinovo.numen.api.network.payload.SharedViewPayload p && p.uuid().equals(id)) ownerView[0] = p.view();
            for (var packet : GameTestKit.received(rig.guest))
                if (packet instanceof com.dwinovo.numen.api.network.payload.SharedViewPayload p && p.uuid().equals(id)) guestView[0] = p.view();
            helper.assertTrue(ownerView[0] != null && guestView[0] != null, "task views not synchronized");
            helper.assertTrue(ownerView[0].getAsJsonObject("status").getAsJsonArray("plan").size() == 2, "owner lost the accepted plan");
            helper.assertTrue(guestView[0].getAsJsonObject("status").getAsJsonArray("plan").size() == 2, "guest lost task plan metadata");
            helper.assertTrue(ownerView[0].has("ownerWaiting") && !guestView[0].has("ownerWaiting"), "owner inbox metadata leaked");
            helper.assertTrue(rig.brain.mind.asked.stream().anyMatch(r -> r.messages().toString().contains("reported_task_plan")), "next model call lost the persistent plan");
            if (!queued[0]) {
                helper.assertTrue(rig.brain.loop.settled(), "plan turn is not settled yet");
                rig.brain.mind.holding = true; rig.brain.mind.say("held task");
                rig.brain.loop.submitPrompt("hold the task turn");
                rig.brain.loop.submitPrompt("OWNER_QUEUE_PRIVATE_TEXT"); queued[0] = true;
            }
            helper.assertTrue(ownerView[0].has("ownerQueue") && ownerView[0].getAsJsonArray("ownerQueue").toString().contains("OWNER_QUEUE_PRIVATE_TEXT"), "owner cannot see the queued message");
            helper.assertTrue(!guestView[0].has("ownerQueue") && !guestView[0].toString().contains("OWNER_QUEUE_PRIVATE_TEXT"), "private queue leaked to visitor");
        });
    }
    @BeforeBatch(batch = "numen_shared")
    public static void prepare(ServerLevel level) { GameTestKit.settleWorld(level, Difficulty.PEACEFUL, GameTestKit.NOON); }

    @GameTest(template = "floor16", timeoutTicks = 100, batch = "numen_shared")
    public static void an_old_approval_finishing_outside_the_latest_page_reaches_both_clients(GameTestHelper helper) throws Exception {
        Rig rig = rig(helper); var id = rig.brain.companion.getUUID();
        SharedCompanions.setShared(rig.owner, id, true);
        var book = rig.brain.loop.sharedChats();
        String old = UUID.randomUUID().toString();
        book.add(rig.guest.getUUID(), "guest", "old action", old, false, 0);
        book.change(old, com.dwinovo.numen.api.brain.SharedChatBook.State.AWAITING_OWNER, "needs approval", "gather wood", "");
        for (int i = 1; i <= 70; i++) {
            String row = UUID.randomUUID().toString();
            book.add(rig.guest.getUUID(), "guest", "chat " + i, row, false, i);
            book.change(row, com.dwinovo.numen.api.brain.SharedChatBook.State.ANSWERED, "answer", "", "");
        }
        String[] states = {"", ""}; boolean[] decided = {false};
        GameTestKit.succeedWhen(helper, () -> {
            var players = List.of(rig.owner, rig.guest);
            for (int i = 0; i < players.size(); i++) for (var packet : GameTestKit.received(players.get(i))) {
                if (packet instanceof com.dwinovo.numen.api.network.payload.SharedViewPayload p && p.uuid().equals(id))
                    for (var item : p.view().getAsJsonArray("rows")) {
                        var row = item.getAsJsonObject();
                        if (row.get("id").getAsString().equals(old)) states[i] = row.get("state").getAsString();
                    }
            }
            if (!decided[0]) {
                helper.assertTrue(states[0].equals("AWAITING_OWNER") && states[1].equals("AWAITING_OWNER"), "old pending card not synchronized");
                SharedCompanions.control(rig.owner, id, old, com.dwinovo.numen.api.network.payload.SharedControlPayload.DENY);
                decided[0] = true;
            }
            helper.assertTrue(states[0].equals("DENIED") && states[1].equals("DENIED"),
                    "out-of-page terminal update was lost: owner=" + states[0] + ", guest=" + states[1]);
        });
    }

    private record Rig(ServerPlayer owner, ServerPlayer guest, BrainGameTests.Brain brain) {}
    private static Rig rig(GameTestHelper helper) throws Exception {
        String suffix = java.util.UUID.randomUUID().toString().substring(0, 6);
        ServerPlayer owner = GameTestKit.presentPlayer(helper, null, "SO_" + suffix);
        ServerPlayer guest = GameTestKit.presentPlayer(helper, null, "SG_" + suffix);
        Replies.hello(owner, Presence.PROTOCOL);
        Replies.hello(guest, Presence.PROTOCOL);
        var brain = new BrainGameTests.Brain(helper, "SA_" + suffix, Files.createTempDirectory("numen-sharing-"), owner.getUUID());
        brain.loop.bind(Slot.PROVIDER, "my:owners-model");
        TestCleanup.whenFinished(helper, brain::close);
        GameTestKit.received(guest);
        return new Rig(owner, guest, brain);
    }

    private static String chat(String reply, String action) {
        var json = new com.google.gson.JsonObject(); json.addProperty("reply", reply); json.addProperty("action", action);
        return json.toString();
    }

    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_shared")
    public static void owner_takeover_of_an_approved_action_never_forwards_the_new_private_answer(GameTestHelper helper) throws Exception {
        Rig rig=rig(helper);var id=rig.brain.companion.getUUID();
        SharedCompanions.setShared(rig.owner,id,true);
        rig.brain.mind.say(chat("Need approval","collect wood")).say("Obsolete action answer").say("NEW_OWNER_PRIVATE_ANSWER");
        SharedCompanions.say(rig.guest,id,"collect wood");
        var stage=new java.util.concurrent.atomic.AtomicInteger();
        var received=new ArrayList<SharedReplyPayload>();
        GameTestKit.succeedWhen(helper,()->{
            for(var p:GameTestKit.received(rig.guest)) if(p instanceof SharedReplyPayload reply)received.add(reply);
            var row=rig.brain.loop.sharedChats().rows().get(0);
            if(stage.get()==0) {
                helper.assertTrue(row.state()==com.dwinovo.numen.api.brain.SharedChatBook.State.AWAITING_OWNER,"proposal pending");
                rig.brain.mind.holding=true;SharedCompanions.control(rig.owner,id,row.id(),1);stage.set(1);
            }
            if(stage.get()==1) {
                helper.assertTrue(rig.brain.mind.asked.size()>=2,"approved action not started");
                Runnable obsolete=rig.brain.mind.heldCallback();
                var applied=OwnerInputs.apply(rig.owner.server,rig.owner.getUUID(),
                        new OwnerInput.Say(id.toString(),"/now private new question"),Venue.PANEL);
                helper.assertTrue(applied.problem()==null,"owner takeover rejected");
                obsolete.run();rig.brain.mind.holding=false;rig.brain.mind.release();stage.set(2);
            }
            helper.assertTrue(rig.brain.loop.settled(),"owner answer not settled");
            helper.assertTrue(received.stream().noneMatch(p->p.text().contains("PRIVATE")||p.text().contains("Obsolete")),
                    "approved action route leaked superseded/private text");
            helper.assertTrue(!rig.brain.loop.sharedChats().get(row.id()).reply().contains("PRIVATE"),"private reply entered guest history");
        });
    }

    @GameTest(template = "floor16", timeoutTicks = 100, batch = "numen_shared")
    public static void rebuilding_a_brain_preserves_pending_shared_messages_and_approval_cards(GameTestHelper helper) throws Exception {
        Rig rig = rig(helper); var id = rig.brain.companion.getUUID();
        SharedCompanions.setShared(rig.owner, id, true);
        SharedCompanions.say(rig.guest,id,"queued question");
        SharedCompanions.say(rig.guest,id,"action proposal");
        var book=rig.brain.loop.sharedChats();
        var second=book.rows().get(1);
        book.change(second.id(),com.dwinovo.numen.api.brain.SharedChatBook.State.AWAITING_OWNER,"approval needed","collect wood","");
        rig.brain.loop.dispose();
        helper.assertTrue(book.rows().get(0).state()==com.dwinovo.numen.api.brain.SharedChatBook.State.QUEUED,
                "brain disposal cancelled a persisted queue entry");
        helper.assertTrue(book.get(second.id()).state()==com.dwinovo.numen.api.brain.SharedChatBook.State.AWAITING_OWNER,
                "brain disposal cancelled an approval card");
        helper.succeed();
    }

    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_shared")
    public static void program_feedback_preempts_chat_and_late_reply_cannot_overwrite_the_requeued_message(GameTestHelper helper) throws Exception {
        Rig rig = rig(helper); var id = rig.brain.companion.getUUID();
        SharedCompanions.setShared(rig.owner, id, true);
        rig.brain.mind.program("numen.time.wait(1)").say(chat("Obsolete chat",null))
                .say("Task feedback processed").say(chat("Retained chat",null));
        rig.brain.loop.submitPrompt("wait for a second");
        var late = new java.util.concurrent.atomic.AtomicReference<Runnable>();
        var checked = new java.util.concurrent.atomic.AtomicBoolean();
        helper.runAfterDelay(5, () -> {
            rig.brain.mind.holding = true;
            SharedCompanions.say(rig.guest,id,"hello during the program");
            SharedCompanions.tick(rig.owner.server);
            late.set(rig.brain.mind.heldCallback());
            helper.assertTrue(rig.brain.loop.sharedChatThinking(),"chat did not start in available slot");
        });
        GameTestKit.succeedWhen(helper, () -> {
            helper.assertTrue(rig.brain.mind.asked.size()>=3,"task feedback has not requested model");
            if(!checked.get()) {
                helper.assertTrue(!rig.brain.loop.sharedChatThinking(),"chat blocked task supervision");
                helper.assertTrue(rig.brain.loop.sharedChats().rows().get(0).state()==com.dwinovo.numen.api.brain.SharedChatBook.State.QUEUED,
                        "yield lost the request");
                late.get().run();
                helper.assertTrue(rig.brain.loop.sharedChats().rows().get(0).state()==com.dwinovo.numen.api.brain.SharedChatBook.State.QUEUED,
                        "late model callback changed the queued message");
                rig.brain.mind.holding=false;rig.brain.mind.release();checked.set(true);
            }
            helper.assertTrue(rig.brain.loop.sharedChats().rows().get(0).reply().equals("Retained chat"),"retained message was not answered");
            helper.assertTrue(rig.brain.mind.asked.size()==4,"message duplicated or task feedback lost");
        });
    }

    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_shared")
    public static void visitor_actions_require_owner_approval_and_cannot_be_approved_twice(GameTestHelper helper) throws Exception {
        Rig rig = rig(helper); var id = rig.brain.companion.getUUID();
        SharedCompanions.setShared(rig.owner, id, true);
        rig.brain.mind.say(chat("主人批准后我再去", "collect wood")).say("Action acknowledged");
        SharedCompanions.say(rig.guest, id, "帮我砍树");
        var done = new java.util.concurrent.atomic.AtomicBoolean();
        GameTestKit.succeedWhen(helper, () -> {
            var row = rig.brain.loop.sharedChats().rows().get(0);
            if (!done.get()) {
                helper.assertTrue(row.state() == com.dwinovo.numen.api.brain.SharedChatBook.State.AWAITING_OWNER, "no owner approval state");
                helper.assertTrue(rig.brain.mind.asked.size()==1, "action ran before approval");
                SharedCompanions.control(rig.guest,id,row.id(),1);
                helper.assertTrue(rig.brain.loop.sharedChats().get(row.id()).state() == row.state(), "guest approved own action");
                SharedCompanions.control(rig.owner,id,row.id(),1);
                SharedCompanions.control(rig.owner,id,row.id(),1);
                done.set(true);
            }
            helper.assertTrue(rig.brain.mind.asked.size()==2, "approved action was missing or duplicated");
            helper.assertTrue(rig.brain.loop.sharedChats().get(row.id()).terminal(), "action run never settled");
            helper.assertTrue(rig.brain.loop.sharedChats().get(row.id()).reply().equals("Action acknowledged"),
                    "guest did not receive the approved action's outward response");
            helper.assertTrue(rig.brain.mind.asked.get(0).tools().isEmpty(), "chat received action tools");
        });
    }

    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_shared")
    public static void program_keeps_running_while_chat_uses_an_available_model_slot(GameTestHelper helper) throws Exception {
        Rig rig = rig(helper); var id = rig.brain.companion.getUUID();
        SharedCompanions.setShared(rig.owner, id, true);
        rig.brain.mind.program("numen.time.wait(5)").say(chat("我还在等呢",null)).say("Task complete");
        rig.brain.loop.submitPrompt("wait for five seconds");
        helper.runAfterDelay(8, () -> {
            helper.assertTrue(rig.brain.loop.phase()==com.dwinovo.numen.api.agent.loop.Phase.TOOLS, "program not running");
            SharedCompanions.say(rig.guest,id,"你在干什么");
        });
        GameTestKit.succeedWhen(helper, () -> {
            var rows = rig.brain.loop.sharedChats().rows();
            helper.assertTrue(!rows.isEmpty() && rows.get(0).state()==com.dwinovo.numen.api.brain.SharedChatBook.State.ANSWERED, "chat did not answer");
            helper.assertTrue(rig.brain.loop.phase()==com.dwinovo.numen.api.agent.loop.Phase.TOOLS, "chat interrupted or waited for task");
            helper.assertTrue(rig.brain.mind.asked.size()==2, "unexpected model calls");
            helper.assertTrue(rig.brain.mind.asked.get(1).tools().isEmpty(), "chat can mutate world");
        });
    }

    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_shared")
    public static void shared_history_status_and_queue_are_synced_without_private_owner_history(GameTestHelper helper) throws Exception {
        Rig rig = rig(helper);var id=rig.brain.companion.getUUID();
        rig.brain.mind.say("PRIVATE_OWNER_SECRET");rig.brain.loop.submitPrompt("PRIVATE_QUESTION");
        SharedCompanions.setShared(rig.owner,id,true);
        rig.brain.mind.say(chat("hello",null));SharedCompanions.say(rig.guest,id,"guest question");
        var seen=new ArrayList<com.dwinovo.numen.api.network.payload.SharedViewPayload>();
        GameTestKit.succeedWhen(helper, () -> {
            for(var payload:GameTestKit.received(rig.guest))
                if(payload instanceof com.dwinovo.numen.api.network.payload.SharedViewPayload v) seen.add(v);
            helper.assertTrue(seen.stream().anyMatch(v->v.view().toString().contains("hello")),"no shared history");
            helper.assertTrue(seen.stream().anyMatch(v->v.view().has("status")&&v.view().has("waiting")),"missing status/queue");
            helper.assertTrue(seen.stream().noneMatch(v->v.view().toString().contains("PRIVATE_")),"private owner history leaked");
        });
    }

    @GameTest(template = "floor16", timeoutTicks = 100, batch = "numen_shared")
    public static void revoked_consultation_cannot_publish_a_late_answer(GameTestHelper helper) throws Exception {
        Rig rig=rig(helper);var id=rig.brain.companion.getUUID();
        SharedCompanions.setShared(rig.owner,id,true);rig.brain.mind.holding=true;
        rig.brain.mind.say(chat("stale secret",null));SharedCompanions.say(rig.guest,id,"hi");
        SharedCompanions.tick(rig.owner.server);
        helper.assertTrue(rig.brain.loop.sharedChatThinking(),"consultation not started");
        SharedCompanions.setShared(rig.owner,id,false);rig.brain.mind.release();
        helper.runAfterDelay(10,()->{
            helper.assertTrue(GameTestKit.received(rig.guest).stream().noneMatch(p->p instanceof SharedReplyPayload),"revoked answer leaked");
            helper.assertTrue(!rig.brain.loop.modelBusy(),"revoked model lease leaked");helper.succeed();
        });
    }

    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_shared")
    public static void an_owner_can_share_chat_without_sharing_management_or_changing_the_model(GameTestHelper helper) throws Exception {
        Rig rig = rig(helper);
        var id = rig.brain.companion.getUUID();
        helper.assertTrue(!SharedCompanions.available(rig.owner.server, rig.guest.getUUID(), id), "private by default");
        helper.assertTrue(!SharedCompanions.setShared(rig.guest, id, true), "guest enabled sharing");
        SharedCompanions.say(rig.guest, id, "not authorized");
        helper.assertTrue(SharedCompanions.setShared(rig.owner, id, true), "owner could not enable sharing");
        helper.assertTrue(OwnerInputs.apply(rig.owner.server, rig.guest.getUUID(), new OwnerInput.Stop(id.toString())).problem() != null,
                "sharing granted stop access");
        rig.brain.mind.say(chat("Hello guest", null));
        SharedCompanions.say(rig.guest, id, "Hello from B");
        List<NumenPayload> received = new ArrayList<>();
        GameTestKit.succeedWhen(helper, () -> {
            received.addAll(GameTestKit.received(rig.guest));
            helper.assertTrue(rig.brain.mind.asked.size() == 1, "the existing owner brain was not called exactly once");
            helper.assertTrue(received.stream().anyMatch(p -> p instanceof SharedReplyPayload reply && reply.text().equals("Hello guest")), "guest got no reply");
            helper.assertTrue(received.stream().noneMatch(p -> p instanceof FeedPayload), "owner Feed leaked to guest");
            helper.assertTrue(received.stream().anyMatch(p -> p instanceof SharedRosterPayload roster
                    && roster.entries().stream().anyMatch(e -> e.uuid().equals(id) && !e.owned())), "guest has no shared directory entry");
            helper.assertTrue("my:owners-model".equals(rig.brain.loop.bound(Slot.PROVIDER)), "model binding changed");
        });
    }

    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_shared")
    public static void a_private_reply_in_flight_is_not_forwarded_to_a_guest_waiting_to_talk(GameTestHelper helper) throws Exception {
        Rig rig = rig(helper);
        var id = rig.brain.companion.getUUID();
        rig.brain.mind.say("Owners private reply").say(chat("Guests reply", null));
        rig.brain.mind.holding = true;
        rig.brain.rooms.say(rig.brain.rooms.of(id), "owner private input", Venue.PANEL);
        SharedCompanions.setShared(rig.owner, id, true);
        SharedCompanions.say(rig.guest, id, "guest input");
        SharedCompanions.tick(rig.owner.server);
        helper.assertTrue(rig.brain.mind.asked.size() == 1, "guest overlapped the private run");
        rig.brain.mind.holding = false;
        rig.brain.mind.release();
        List<SharedReplyPayload> received = new ArrayList<>();
        GameTestKit.succeedWhen(helper, () -> {
            for (var p : GameTestKit.received(rig.guest)) if (p instanceof SharedReplyPayload reply) received.add(reply);
            helper.assertTrue(received.stream().anyMatch(p -> p.text().equals("Guests reply")), "guest did not get its queued answer");
            helper.assertTrue(received.stream().noneMatch(p -> p.text().equals("Owners private reply")), "private in-flight reply leaked");
            helper.assertTrue(rig.brain.mind.asked.size() == 2, "wrong number of calls on the owner's brain");
        });
    }

    @GameTest(template = "floor16", timeoutTicks = 80, batch = "numen_shared")
    public static void revoking_sharing_discards_messages_that_have_not_reached_the_model(GameTestHelper helper) throws Exception {
        Rig rig = rig(helper);
        var id = rig.brain.companion.getUUID();
        SharedCompanions.setShared(rig.owner, id, true);
        SharedCompanions.say(rig.guest, id, "queued before revocation");
        SharedCompanions.setShared(rig.owner, id, false);
        SharedCompanions.say(rig.guest, id, "after revocation");
        SharedCompanions.tick(rig.owner.server);
        helper.runAfterDelay(5, () -> {
            helper.assertTrue(rig.brain.mind.asked.isEmpty(), "revoked message consumed the owner's model");
            helper.assertTrue(!SharedCompanions.available(rig.owner.server, rig.guest.getUUID(), id), "sharing stayed enabled");
            helper.succeed();
        });
    }
    @GameTest(template = "floor16", timeoutTicks = 80, batch = "numen_shared")
    public static void explicit_cancel_also_cancels_queued_guest_messages(GameTestHelper helper) throws Exception {
        Rig rig = rig(helper);
        var id = rig.brain.companion.getUUID();
        SharedCompanions.setShared(rig.owner, id, true);
        SharedCompanions.say(rig.guest, id, "queued before stop");
        rig.brain.loop.submitPrompt("取消任务");
        SharedCompanions.tick(rig.owner.server);
        helper.runAfterDelay(5, () -> {
            helper.assertTrue(rig.brain.mind.asked.isEmpty(), "owner stop left shared messages queued");
            helper.succeed();
        });
    }

    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_shared")
    public static void pause_keeps_guest_messages_until_the_owner_resumes(GameTestHelper helper) throws Exception {
        Rig rig = rig(helper);
        var id = rig.brain.companion.getUUID();
        SharedCompanions.setShared(rig.owner, id, true);
        SharedCompanions.say(rig.guest, id, "queued before pause");
        rig.brain.loop.abort();
        SharedCompanions.tick(rig.owner.server);
        helper.assertTrue(rig.brain.mind.asked.isEmpty(), "guest bypassed the owner's pause");
        rig.brain.mind.say("Owner resumed").say(chat("Retained guest reply", null));
        rig.brain.loop.submitPrompt("恢复任务");
        List<SharedReplyPayload> received = new ArrayList<>();
        GameTestKit.succeedWhen(helper, () -> {
            for (var p : GameTestKit.received(rig.guest)) if (p instanceof SharedReplyPayload reply) received.add(reply);
            helper.assertTrue(received.stream().anyMatch(p -> p.text().equals("Retained guest reply")), "pause lost queued guest input");
            helper.assertTrue(received.stream().noneMatch(p -> p.text().equals("Owner resumed")), "owner reply leaked");
            helper.assertTrue(rig.brain.mind.asked.size() == 2, "queued guest input was duplicated");
        });
    }

    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_shared")
    public static void owner_priority_during_guest_thinking_does_not_leak_the_private_reply(GameTestHelper helper) throws Exception {
        Rig rig = rig(helper);
        var id = rig.brain.companion.getUUID();
        SharedCompanions.setShared(rig.owner, id, true);
        rig.brain.mind.holding = true;
        rig.brain.mind.say(chat("Obsolete guest reply", null)).say("Owners new private answer").say(chat("Resumed guest answer", null));
        SharedCompanions.say(rig.guest, id, "guest question");
        SharedCompanions.tick(rig.owner.server);
        helper.assertTrue(rig.brain.mind.asked.size() == 1, "guest exchange never started");
        var applied = OwnerInputs.apply(rig.owner.server, rig.owner.getUUID(),
                new OwnerInput.Say(id.toString(), "/now 先过来"), Venue.PANEL);
        helper.assertTrue(applied.problem() == null && rig.brain.mind.asked.size() == 2,
                "priority message waited for old model generation");
        rig.brain.mind.holding = false;
        rig.brain.mind.release();
        List<SharedReplyPayload> received = new ArrayList<>();
        GameTestKit.succeedWhen(helper, () -> {
            for (var p : GameTestKit.received(rig.guest)) if (p instanceof SharedReplyPayload reply) received.add(reply);
            helper.assertTrue(rig.brain.loop.settled(), "owner exchange did not finish");
            helper.assertTrue(received.stream().anyMatch(p -> p.text().equals("Resumed guest answer")), "yield lost guest request");
            helper.assertTrue(received.stream().noneMatch(p -> p.text().equals("Owners new private answer") || p.text().equals("Obsolete guest reply")),
                    "superseded/private reply leaked: " + received);
        });
    }

    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_shared")
    public static void public_chat_is_owner_opt_in_and_reaches_a_bystander(GameTestHelper helper) throws Exception {
        Rig rig = rig(helper);
        var id = rig.brain.companion.getUUID();
        ServerPlayer bystander = GameTestKit.presentPlayer(helper, null, "View_" + id.toString().substring(0, 6));
        helper.assertTrue(!com.dwinovo.numen.api.brain.PublicChat.enabled(rig.owner.server, id), "public by default");
        helper.assertTrue(!SharedCompanions.setPublicChat(rig.guest, id, true), "guest changed public visibility");
        helper.assertTrue(SharedCompanions.setPublicChat(rig.owner, id, true), "owner cannot publish");
        SharedCompanions.setShared(rig.owner, id, true);
        GameTestKit.said(bystander);
        rig.brain.mind.say(chat("Public AI reply", null));
        SharedCompanions.say(rig.guest, id, "Public guest message");
        List<String> seen = new ArrayList<>();
        GameTestKit.succeedWhen(helper, () -> {
            GameTestKit.said(bystander).forEach(line -> seen.add(line.text().getString()));
            helper.assertTrue(seen.stream().anyMatch(line -> line.contains("Public guest message")), "guest message was not public");
            helper.assertTrue(seen.stream().anyMatch(line -> line.contains("Public AI reply")), "reply was not public");
            helper.assertTrue("my:owners-model".equals(rig.brain.loop.bound(Slot.PROVIDER)), "public switch changed model");
        });
    }

    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_shared")
    public static void owner_chat_is_public_and_turning_it_off_hides_an_in_flight_answer(GameTestHelper helper) throws Exception {
        Rig rig = rig(helper);
        var id = rig.brain.companion.getUUID();
        SharedCompanions.setPublicChat(rig.owner, id, true);
        rig.brain.mind.say("Answer after visibility was disabled");
        rig.brain.mind.holding = true;
        GameTestKit.said(rig.guest);
        var applied = OwnerInputs.apply(rig.owner.server, rig.owner.getUUID(),
                new OwnerInput.Say(id.toString(), "Public owner message"), Venue.PANEL);
        helper.assertTrue(applied.problem() == null, "owner input was refused");
        List<String> seen = new ArrayList<>();
        GameTestKit.said(rig.guest).forEach(line -> seen.add(line.text().getString()));
        helper.assertTrue(seen.stream().anyMatch(line -> line.contains("Public owner message")), "owner message was not public");
        helper.assertTrue(rig.brain.mind.asked.size() == 1, "owner model call did not start");
        SharedCompanions.setPublicChat(rig.owner, id, false);
        rig.brain.mind.holding = false;
        rig.brain.mind.release();
        GameTestKit.succeedWhen(helper, () -> {
            GameTestKit.said(rig.guest).forEach(line -> seen.add(line.text().getString()));
            helper.assertTrue(rig.brain.loop.settled(), "owner response not complete");
            helper.assertTrue(seen.stream().noneMatch(line -> line.contains("Answer after visibility was disabled")), "disabled public chat leaked a reply");
        });
    }

    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_shared")
    public static void enabling_public_chat_does_not_publish_a_private_reply_already_in_flight(GameTestHelper helper) throws Exception {
        Rig rig = rig(helper);
        var id = rig.brain.companion.getUUID();
        rig.brain.mind.say("Held private answer");
        rig.brain.mind.holding = true;
        rig.brain.rooms.say(rig.brain.rooms.of(id), "private question", Venue.PANEL);
        helper.assertTrue(rig.brain.mind.asked.size() == 1, "private model call did not start");
        SharedCompanions.setPublicChat(rig.owner, id, true);
        GameTestKit.said(rig.guest);
        rig.brain.mind.holding = false;
        rig.brain.mind.release();
        List<String> seen = new ArrayList<>();
        GameTestKit.succeedWhen(helper, () -> {
            GameTestKit.said(rig.guest).forEach(line -> seen.add(line.text().getString()));
            helper.assertTrue(rig.brain.loop.settled(), "private response not complete");
            helper.assertTrue(seen.stream().noneMatch(line -> line.contains("Held private answer")), "private in-flight reply became public");
        });
    }

}
