package com.dwinovo.numen.plugins.minecraft.e2e;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * 客户端必装:没装 Numen 的客户端(原版客户端)在进世界之前就被拒绝。拒绝的是 Forge 自己的登录握手:
 * 凭据频道 {@code numen:installed} 不接受没有这条频道的对端,服务端点名这条频道对不上,随后断开。
 */
class JoinTest extends Scenario {

    @Test
    void a_client_without_numen_is_refused_before_it_enters() throws Exception {
        Bot refused = Bot.refused(SPEC, "e2e_joiner", "en_us", List.of());

        assertEquals(Set.of("numen:installed"), refused.rejectedChannels(), "the server named the wrong channels");
        assertFalse(console("list").contains("e2e_joiner"), "the refused client is on the server's list");
    }
}
