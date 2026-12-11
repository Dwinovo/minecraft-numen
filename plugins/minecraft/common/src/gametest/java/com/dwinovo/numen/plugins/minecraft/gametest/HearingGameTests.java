package com.dwinovo.numen.plugins.minecraft.gametest;

import com.dwinovo.numen.api.gametest.Checks;
import com.dwinovo.numen.api.agent.llm.ConvoState;
import com.dwinovo.numen.api.agent.inbox.EventTypes;
import com.dwinovo.numen.api.entity.Companions;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.gametest.Bodies;
import com.dwinovo.numen.api.gametest.GameBrain;
import net.minecraft.core.BlockPos;
import com.dwinovo.numen.api.gametest.BeforeBatch;
import com.dwinovo.numen.api.gametest.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.OutgoingChatMessage;
import net.minecraft.network.chat.PlayerChatMessage;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.UUID;

import static com.dwinovo.numen.plugins.minecraft.gametest.GameTestKit.succeedWhen;

/**
 * 原版私信怎么到她的座位:她主人的私信是主人的话,别的人的私信是旁听(主人的大脑是 {@link GameBrain})。
 */
public class HearingGameTests {

    @BeforeBatch(batch = "numen_hearing")
    public static void prepareBatch(ServerLevel level) {
        GameTestKit.settleWorld(level, Difficulty.PEACEFUL, GameTestKit.NOON);
    }

    private static NumenPlayer companion(GameTestHelper helper, UUID owner, String name, int x) {
        return Bodies.summon(helper.getLevel().getServer(), owner, name, helper.getLevel(),
                Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(x, 2, 8))));
    }

    /** 原版 {@code /msg} 把话送到收话人手里的最后一步(它的 {@code MsgCommand.sendMessage} 是私有的,所以照它的写法重做)。 */
    private static void whisper(ServerPlayer from, NumenPlayer to, String text) {
        to.sendChatMessage(OutgoingChatMessage.create(PlayerChatMessage.unsigned(from.getUUID(), text)), false,
                ChatType.bind(ChatType.MSG_COMMAND_INCOMING, from.createCommandSourceStack()));
    }

    /** 主人的话进模型的样子:{@code <query ... from="player@短码 (名字)">话</query>},没有说话地方的记号。 */
    private static final String OWNER_QUERY = "<query day=\"\\d+\" t=\"\\d\\d:\\d\\d\" from=\"player@[0-9a-f]+ \\(gt_hear_owner\\)\">%s</query>";

    private static boolean sawOwnerQuery(BrainGameTests.Scripted mind, String words) {
        java.util.regex.Pattern shape = java.util.regex.Pattern.compile(OWNER_QUERY.formatted(java.util.regex.Pattern.quote(words)));
        return mind.asked.stream().flatMap(r -> r.messages().stream()).anyMatch(m -> m instanceof ConvoState.Msg.User u
                && shape.matcher(u.content()).find());
    }

    /** 她的主人私信她:话就是主人的话,和面板里说的是同一种队列条目(没有说话地方的记号)、叫醒她。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_hearing")
    public static void an_owners_whisper_is_his_words_like_the_panels_and_wakes_her(GameTestHelper helper) {
        var server = helper.getLevel().getServer();
        ServerPlayer owner = GameTestKit.presentPlayer(helper, null, "gt_hear_owner");
        NumenPlayer her = companion(helper, owner.getUUID(), "gt_hear_her", 8);
        BrainGameTests.Scripted mind = new BrainGameTests.Scripted().program("return 1 + 1").say("在的");
        GameBrain brain = GameBrain.sit(server, her, mind);
        boolean[] spoken = {false};

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, brain.ready(), "her brain has not taken the seat");
            if (!spoken[0]) {
                whisper(owner, her, "你好");
                spoken[0] = true;
            }
            Checks.assertTrue(helper, sawOwnerQuery(mind, "你好"),
                    "her request does not carry the owner's words as the panel's entry: " + mind.asked);
            brain.close();
            Companions.dismiss(server, owner.getUUID(), List.of(her.getUUID()));
            GameTestKit.leave(owner);
        });
    }

    /** 不是她的主人的玩家私聊她:是旁听,标着是谁说的,不叫醒她。 */
    @GameTest(template = "floor16", timeoutTicks = 100, batch = "numen_hearing")
    public static void a_strangers_whisper_is_overheard_and_does_not_wake_her(GameTestHelper helper) {
        var server = helper.getLevel().getServer();
        ServerPlayer creator = GameTestKit.presentPlayer(helper, null, "gt_over_creator");
        ServerPlayer stranger = GameTestKit.presentPlayer(helper, null, "gt_over_stranger");
        NumenPlayer her = companion(helper, creator.getUUID(), "gt_over_her", 8);
        BrainGameTests.Scripted mind = new BrainGameTests.Scripted().say("不该答");
        GameBrain brain = GameBrain.sit(server, her, mind);
        boolean[] spoken = {false};

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, brain.ready(), "her brain has not taken the seat");
            if (!spoken[0]) {
                whisper(stranger, her, "喂");
                spoken[0] = true;
            }
            Checks.assertTrue(helper, brain.host().inbox().entries().stream().anyMatch(e -> e.type().equals(EventTypes.TALK)
                            && e.text().contains("喂") && e.text().contains("player@")),
                    "she did not overhear the stranger: " + brain.host().inbox().entries());
            Checks.assertTrue(helper, mind.asked.isEmpty(), "an overheard line woke her");
            brain.close();
            Companions.dismiss(server, creator.getUUID(), List.of(her.getUUID()));
            GameTestKit.leave(stranger);
            GameTestKit.leave(creator);
        });
    }
}
