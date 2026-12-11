package com.dwinovo.numen.plugins.minecraft.e2e;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static com.dwinovo.numen.plugins.minecraft.e2e.FakeModel.say;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 用原版私聊跟她说话:她是玩家列表里的一个真玩家;主人 {@code /msg} 她和在面板里对她说话是同一回事——服务端把话送到主人客户端上
 * 她的大脑(假模型被问到),她的回话进主人客户端上她的聊天记录(聊天框里那一行由主人的客户端照这份记录画,服务端不替她发聊天)。
 * 不是她的主人的玩家私聊她,只是旁听,不叫醒她。
 */
class WhisperTest extends Scenario {

    @Test
    void a_summoned_companion_is_a_player_who_answers_her_owners_private_message() throws Exception {
        HeadlessOwner owner = joinOwner("e2e_whisperer", "zh_cn");
        UUID mia = summon(owner, "Mia");
        assertTrue(console("list").contains("Mia"), "she is not on the player list");
        MODEL.whenHeard("你好", say("你好呀,我在。"));

        owner.bot().command("msg Mia 你好");

        owner.until("her answer in her log on the owner's client", () -> owner.loggedWords(mia, "你好呀,我在。"));
        assertTrue(MODEL.wasToldAbout("你好"), "her brain was never asked about the whisper");
    }

    @Test
    void a_strangers_private_message_is_only_overheard() throws Exception {
        HeadlessOwner owner = joinOwner("e2e_host_of_pet", "en_us");
        summon(owner, "Nao");
        HeadlessOwner stranger = joinOwner("e2e_stranger", "en_us");
        MODEL.whenHeard("psst", say("should not answer"));

        stranger.bot().command("msg Nao psst");
        Thread.sleep(2000);

        assertFalse(MODEL.wasToldAbout("psst"), "a stranger's whisper woke her");
    }
}
