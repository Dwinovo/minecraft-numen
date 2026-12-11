package com.dwinovo.numen.api.gametest;

import com.dwinovo.numen.api.data.ModLanguageData.Keys;
import com.dwinovo.numen.api.platform.NeoForgeNetworkChannel;
import com.dwinovo.numen.api.platform.Services;
import com.mojang.authlib.GameProfile;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.event.RegisterConfigurationTasksEvent;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

import java.util.UUID;

/**
 * 客户端必装,在配置阶段问。连上来的客户端拿不出我们的凭据(没装我们的客户端)就被断开,话里说要装哪一版;装着的进得来。
 * 拒绝它的是我们的凭据,不是 NeoForge 的协商:我们的频道在协商里都是可选的,否则装着我们的客户端也进不了没装我们的服务器。
 * 连接是 {@link OwnerLine}:没配过频道表的是没装我们的客户端的样子,配过的是装齐了的。
 */
@PrefixGameTestTemplate(false)
public final class NeoForgeHandshakeTests {

    private NeoForgeHandshakeTests() {}

    @GameTest(templateNamespace = "numen", template = "floor16", batch = "numen_client_required")
    public static void a_client_without_numen_is_refused_while_configuring(GameTestHelper helper) {
        OwnerLine vanilla = new OwnerLine(false);
        var listener = configuring(helper, vanilla, "gametest_vanilla_joiner");

        boolean negotiated = NetworkRegistry.initializeOtherConnection(listener);
        helper.assertTrue(negotiated && vanilla.disconnects.isEmpty(),
                "NeoForge's negotiation refused a client without our channels, so they are not optional: " + vanilla.disconnects);

        channel().refuseWithoutProof(new RegisterConfigurationTasksEvent(listener));

        helper.assertTrue(vanilla.disconnects.size() == 1
                        && vanilla.disconnects.peek().getContents() instanceof TranslatableContents said
                        && said.getKey().equals(Keys.CLIENT_REQUIRED),
                "a client without Numen was not refused with the reason: " + vanilla.disconnects);
        helper.succeed();
    }

    @GameTest(templateNamespace = "numen", template = "floor16", batch = "numen_client_required")
    public static void a_client_with_numen_is_let_in(GameTestHelper helper) {
        OwnerLine installed = new OwnerLine(true);
        var listener = configuring(helper, installed, "gametest_numen_joiner");

        channel().refuseWithoutProof(new RegisterConfigurationTasksEvent(listener));

        helper.assertTrue(installed.disconnects.isEmpty(), "a client with Numen was refused: " + installed.disconnects);
        helper.succeed();
    }

    private static ServerConfigurationPacketListenerImpl configuring(GameTestHelper helper, OwnerLine line, String name) {
        return new ServerConfigurationPacketListenerImpl(helper.getLevel().getServer(), line,
                CommonListenerCookie.createInitial(new GameProfile(UUID.randomUUID(), name), false));
    }

    private static NeoForgeNetworkChannel channel() {
        return (NeoForgeNetworkChannel) Services.network();
    }
}
