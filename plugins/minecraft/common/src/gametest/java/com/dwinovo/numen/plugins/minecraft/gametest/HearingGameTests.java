package com.dwinovo.numen.plugins.minecraft.gametest;

import com.dwinovo.numen.api.agent.llm.ConvoState;
import com.dwinovo.numen.api.agent.inbox.EventTypes;
import com.dwinovo.numen.api.entity.Companions;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.gametest.Bodies;
import com.dwinovo.numen.api.gametest.GameBrain;
import com.dwinovo.numen.api.gametest.OwnerLine;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.BeforeBatch;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.OutgoingChatMessage;
import net.minecraft.network.chat.PlayerChatMessage;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.UUID;

import static com.dwinovo.numen.plugins.minecraft.gametest.GameTestKit.succeedWhen;

/**
 * 原版私信怎么到她的座位、她直接说出口的话怎么回去:她主人的私信是主人的话,别的人的私信是旁听;她说的每一句都以原版聊天行发给她的主人
 * (主人的大脑是 {@link GameBrain})。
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

    /** 她的话在主人的聊天栏里只有一种样子:原版 {@code chat.type.text}(名字,话)。 */
    private static List<String> chatLines(ServerPlayer owner, String name) {
        List<String> out = new java.util.ArrayList<>();
        for (OwnerLine.Said line : GameTestKit.said(owner)) {
            if (line.text().getContents() instanceof TranslatableContents tc && tc.getKey().equals("chat.type.text")
                    && tc.getArgs().length == 2 && String.valueOf(tc.getArgs()[0]).equals(name)) {
                out.add(String.valueOf(tc.getArgs()[1]));
            }
        }
        return out;
    }

    /** 主人的话进模型的样子:{@code <query ... from="player@短码 (名字)">话</query>},没有说话地方的记号。 */
    private static final String OWNER_QUERY = "<query day=\"\\d+\" t=\"\\d\\d:\\d\\d\" from=\"player@[0-9a-f]+ \\(gt_hear_owner\\)\">%s</query>";

    private static boolean sawOwnerQuery(BrainGameTests.Scripted mind, String words) {
        java.util.regex.Pattern shape = java.util.regex.Pattern.compile(OWNER_QUERY.formatted(java.util.regex.Pattern.quote(words)));
        return mind.asked.stream().flatMap(r -> r.messages().stream()).anyMatch(m -> m instanceof ConvoState.Msg.User u
                && shape.matcher(u.content()).find());
    }

    /**
     * 她的主人私信她:话就是主人的话,和面板里说的是同一种队列条目(没有说话地方的记号)、叫醒她;她的回答和她说的别的话一样,
     * 以一行原版聊天回给他。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_hearing")
    public static void an_owners_whisper_is_his_words_like_the_panels_and_her_answer_reaches_him_in_chat(GameTestHelper helper) {
        var server = helper.getLevel().getServer();
        ServerPlayer owner = GameTestKit.presentVanillaPlayer(helper, null, "gt_hear_owner", "en_us");
        NumenPlayer her = companion(helper, owner.getUUID(), "gt_hear_her", 8);
        BrainGameTests.Scripted mind = new BrainGameTests.Scripted().program("return 1 + 1").say("在的");
        GameBrain brain = GameBrain.sit(server, her, mind);
        GameTestKit.said(owner);
        List<String> toOwner = new java.util.ArrayList<>();
        boolean[] spoken = {false};

        succeedWhen(helper, () -> {
            helper.assertTrue(brain.ready(), "her brain has not taken the seat");
            if (!spoken[0]) {
                whisper(owner, her, "你好");
                spoken[0] = true;
            }
            helper.assertTrue(sawOwnerQuery(mind, "你好"),
                    "her request does not carry the owner's words as the panel's entry: " + mind.asked);
            toOwner.addAll(chatLines(owner, "gt_hear_her"));
            helper.assertTrue(toOwner.equals(List.of("在的")),
                    "the owner did not get exactly her answer as one vanilla chat line: " + toOwner);
            brain.close();
            Companions.dismiss(server, owner.getUUID(), List.of(her.getUUID()));
            GameTestKit.leave(owner);
        });
    }

    /** 主人在面板里问她:她的回答照样以一行原版聊天发给他,面板自己也画它——服务端不分他是在哪儿问的。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_hearing")
    public static void her_direct_words_reach_the_owner_as_one_vanilla_chat_line(GameTestHelper helper) {
        var server = helper.getLevel().getServer();
        ServerPlayer owner = GameTestKit.presentVanillaPlayer(helper, null, "gt_hear_owner", "en_us");
        NumenPlayer her = companion(helper, owner.getUUID(), "gt_hear_her", 8);
        BrainGameTests.Scripted mind = new BrainGameTests.Scripted().say("好呀");
        GameBrain brain = GameBrain.sit(server, her, mind);
        GameTestKit.said(owner);
        List<String> toOwner = new java.util.ArrayList<>();
        boolean[] asked = {false};

        succeedWhen(helper, () -> {
            helper.assertTrue(brain.ready(), "her brain has not taken the seat");
            if (!asked[0]) {
                brain.host().submitPrompt("在吗");
                asked[0] = true;
            }
            toOwner.addAll(chatLines(owner, "gt_hear_her"));
            helper.assertTrue(toOwner.equals(List.of("好呀")), "the owner did not get her words as one chat line: " + toOwner);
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
        ServerPlayer stranger = GameTestKit.presentVanillaPlayer(helper, null, "gt_over_stranger", "en_us");
        NumenPlayer her = companion(helper, creator.getUUID(), "gt_over_her", 8);
        BrainGameTests.Scripted mind = new BrainGameTests.Scripted().say("不该答");
        GameBrain brain = GameBrain.sit(server, her, mind);
        boolean[] spoken = {false};

        succeedWhen(helper, () -> {
            helper.assertTrue(brain.ready(), "her brain has not taken the seat");
            if (!spoken[0]) {
                whisper(stranger, her, "喂");
                spoken[0] = true;
            }
            helper.assertTrue(brain.host().inbox().entries().stream().anyMatch(e -> e.type().equals(EventTypes.TALK)
                            && e.text().contains("喂") && e.text().contains("player@")),
                    "she did not overhear the stranger: " + brain.host().inbox().entries());
            helper.assertTrue(mind.asked.isEmpty(), "an overheard line woke her");
            brain.close();
            Companions.dismiss(server, creator.getUUID(), List.of(her.getUUID()));
            GameTestKit.leave(stranger);
            GameTestKit.leave(creator);
        });
    }
}
