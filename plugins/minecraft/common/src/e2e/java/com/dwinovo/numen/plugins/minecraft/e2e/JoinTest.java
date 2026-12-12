package com.dwinovo.numen.plugins.minecraft.e2e;

import net.kyori.adventure.text.TranslatableComponent;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 客户端必装:没装 Numen 的客户端(原版客户端)在进世界之前就被拒绝。Fabric 上话是我们的,里面说服务器装的是哪一版,
 * 它没有我们的语言文件,屏幕上显示的是随话带来的那一句(服务端语言表里的);Forge 上拒绝的是它自己的登录握手:
 * 凭据频道 {@code numen:installed} 不接受没有这条频道的对端,断开的话是 Forge 的。
 */
class JoinTest extends Scenario {

    @Test
    void a_client_without_numen_is_refused_before_it_enters_and_told_which_version_to_install() throws Exception {
        Bot refused = Bot.refused(SPEC, "e2e_joiner", "en_us", List.of());

        if (SPEC.platform().equals("forge")) {
            assertEquals(Set.of("numen:installed"), refused.rejectedChannels(), "the server named the wrong channels");
            assertEquals("Connection closed - mismatched mod channel list", Text.plain(refused.refusal()));
            assertFalse(console("list").contains("e2e_joiner"), "the refused client is on the server's list");
            return;
        }
        TranslatableComponent said = assertInstanceOf(TranslatableComponent.class, refused.refusal(),
                "the refusal carries no language key: " + refused.refusal());
        assertEquals("numen.disconnect.client_required", said.key());
        assertTrue(said.fallback() != null && said.fallback().contains("Install the same version of Numen"),
                "a client without our language file is shown nothing readable: " + said.fallback());
        assertEquals(1, said.arguments().size(), "the refusal does not name the server's version: " + said);
        assertFalse(console("list").contains("e2e_joiner"), "the refused client is on the server's list");
    }
}
