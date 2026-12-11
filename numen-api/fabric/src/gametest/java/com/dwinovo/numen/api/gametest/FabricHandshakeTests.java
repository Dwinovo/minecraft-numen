package com.dwinovo.numen.api.gametest;

import com.dwinovo.numen.api.data.ModLanguageData.Keys;
import com.dwinovo.numen.api.network.payload.InstalledPayload;
import com.mojang.authlib.GameProfile;
import net.fabricmc.fabric.api.networking.v1.ServerConfigurationConnectionEvents;
import net.fabricmc.fabric.impl.networking.CommonRegisterPayload;
import net.fabricmc.fabric.impl.networking.server.ServerNetworkingImpl;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;

import java.util.Set;
import java.util.UUID;

/**
 * 客户端必装,在配置阶段问。连上来的客户端没有报上我们的凭据(没装我们的客户端)就被断开,话里说要装哪一版;报上了的进得来。
 * 连接是 {@link OwnerLine},没有真客户端:客户端在配置阶段报频道的那一步(先商定通用包的版本,再报频道),这里替它直接登记。
 */
public final class FabricHandshakeTests {

    /** Fabric 通用包协议目前只有这一个版本。 */
    private static final int COMMON_PACKET_VERSION = 1;

    @GameTest(template = "numen:floor16", batch = "numen_client_required")
    public void a_client_without_numen_is_refused_while_configuring(GameTestHelper helper) {
        OwnerLine vanilla = new OwnerLine(false);
        var listener = configuring(helper, vanilla, "gametest_vanilla_joiner");

        ServerConfigurationConnectionEvents.CONFIGURE.invoker().onSendConfiguration(listener, helper.getLevel().getServer());

        helper.assertTrue(vanilla.disconnects.size() == 1
                        && vanilla.disconnects.peek().getContents() instanceof TranslatableContents said
                        && said.getKey().equals(Keys.CLIENT_REQUIRED),
                "a client without Numen was not refused with the reason: " + vanilla.disconnects);
        helper.succeed();
    }

    @GameTest(template = "numen:floor16", batch = "numen_client_required")
    public void a_client_with_numen_is_let_in(GameTestHelper helper) {
        OwnerLine installed = new OwnerLine(false);
        var listener = configuring(helper, installed, "gametest_numen_joiner");
        var addon = ServerNetworkingImpl.getAddon(listener);
        addon.onCommonVersionPacket(COMMON_PACKET_VERSION);
        addon.onCommonRegisterPacket(new CommonRegisterPayload(COMMON_PACKET_VERSION, CommonRegisterPayload.CONFIGURATION_PHASE,
                Set.of(InstalledPayload.TYPE.id())));

        ServerConfigurationConnectionEvents.CONFIGURE.invoker().onSendConfiguration(listener, helper.getLevel().getServer());

        helper.assertTrue(installed.disconnects.isEmpty(), "a client with Numen was refused: " + installed.disconnects);
        helper.succeed();
    }

    private static ServerConfigurationPacketListenerImpl configuring(GameTestHelper helper, OwnerLine line, String name) {
        return new ServerConfigurationPacketListenerImpl(helper.getLevel().getServer(), line,
                CommonListenerCookie.createInitial(new GameProfile(UUID.randomUUID(), name), false));
    }
}
