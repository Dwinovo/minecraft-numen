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

/** 两位玩家共用同一只同伴:授权、原有模型、回话对象、撤回与在飞私人回复隔离。 */
public class SharedCompanionGameTests {
    @BeforeBatch(batch = "numen_shared")
    public static void prepare(ServerLevel level) { GameTestKit.settleWorld(level, Difficulty.PEACEFUL, GameTestKit.NOON); }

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
        rig.brain.mind.say("Hello guest");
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
        rig.brain.mind.say("Owners private reply").say("Guests reply");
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
    public static void the_owners_stop_also_cancels_queued_guest_messages(GameTestHelper helper) throws Exception {
        Rig rig = rig(helper);
        var id = rig.brain.companion.getUUID();
        SharedCompanions.setShared(rig.owner, id, true);
        SharedCompanions.say(rig.guest, id, "queued before stop");
        rig.brain.loop.abort();
        SharedCompanions.tick(rig.owner.server);
        helper.runAfterDelay(5, () -> {
            helper.assertTrue(rig.brain.mind.asked.isEmpty(), "owner stop left shared messages queued");
            helper.succeed();
        });
    }

}
