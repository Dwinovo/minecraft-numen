package com.dwinovo.numen.api.gametest;

import com.dwinovo.numen.api.data.ModLanguageData.Keys;
import com.dwinovo.numen.api.platform.ClientProofTask;
import com.mojang.authlib.GameProfile;
import net.minecraft.gametest.framework.GameTestGenerator;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundPingPacket;
import net.minecraft.network.protocol.common.ServerboundPongPacket;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.server.network.ConfigurationTask;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.config.ConfigurationTaskContext;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 客户端必装,在配置阶段问。连上来的客户端对端频道表里没有我们的凭据(没装我们的客户端)就被断开,话里说要装哪一版;有的进得来。
 * 连接是 {@link OwnerLine},没有真客户端:频道表由它的配法给(装着我们的有全部频道,没装的是空表),
 * 问的那一步照真的走——发 ping,客户端的 pong 经原版的 {@code handlePong} 回到它。
 *
 * <p>用例经生成器交出:这样测试名与模板名与套件里的用例同一个写法({@code numen:floor16}),不经 Forge 按类给模板加的前缀。
 */
public final class ForgeHandshakeTests {

    private ForgeHandshakeTests() {}

    @GameTestGenerator
    public static Collection<TestFunction> tests() {
        return List.of(
                new TestFunction("numen_client_required",
                        "numen_gametest.forgehandshaketests.a_client_without_numen_is_refused_while_configuring",
                        "numen:floor16", Rotation.NONE, 100, 0, true, 1, 1, ForgeHandshakeTests::refusesAClientWithoutNumen),
                new TestFunction("numen_client_required",
                        "numen_gametest.forgehandshaketests.a_client_with_numen_is_let_in",
                        "numen:floor16", Rotation.NONE, 100, 0, true, 1, 1, ForgeHandshakeTests::letsInAClientWithNumen));
    }

    private static void refusesAClientWithoutNumen(GameTestHelper helper) {
        OwnerLine vanilla = new OwnerLine(false);
        List<ConfigurationTask.Type> finished = askAndAnswer(helper, vanilla, "gametest_vanilla_joiner");

        helper.assertTrue(vanilla.disconnects.size() == 1
                        && vanilla.disconnects.peek().getContents() instanceof TranslatableContents said
                        && said.getKey().equals(Keys.CLIENT_REQUIRED),
                "a client without Numen was not refused with the reason: " + vanilla.disconnects);
        helper.assertTrue(finished.isEmpty(), "the configuration went on for a client without Numen");
        // 拒绝不是 Forge 的频道协商做的:没有我们频道的客户端在协商里照样放行
        helper.assertTrue(NetworkRegistry.validateChannels(Map.of(), true) == null,
                "Forge's own negotiation refused a client without our channels");
        helper.succeed();
    }

    private static void letsInAClientWithNumen(GameTestHelper helper) {
        OwnerLine installed = new OwnerLine(true);
        List<ConfigurationTask.Type> finished = askAndAnswer(helper, installed, "gametest_numen_joiner");

        helper.assertTrue(installed.disconnects.isEmpty(), "a client with Numen was refused: " + installed.disconnects);
        helper.assertTrue(finished.size() == 1, "the configuration did not go on for a client with Numen");
        helper.succeed();
    }

    /** 排上的那一步开始(发出 ping),客户端立刻原样回 pong;返回这一步放行了没有。 */
    private static List<ConfigurationTask.Type> askAndAnswer(GameTestHelper helper, OwnerLine line, String name) {
        var listener = new ServerConfigurationPacketListenerImpl(helper.getLevel().getServer(), line,
                CommonListenerCookie.createInitial(new GameProfile(UUID.randomUUID(), name)));
        List<Packet<?>> sent = new ArrayList<>();
        List<ConfigurationTask.Type> finished = new ArrayList<>();
        new ClientProofTask(line).start(new ConfigurationTaskContext(line, sent::add, finished::add));
        helper.assertTrue(sent.size() == 1 && sent.get(0) instanceof ClientboundPingPacket,
                "the step did not ping the client: " + sent);
        listener.handlePong(new ServerboundPongPacket(((ClientboundPingPacket) sent.get(0)).getId()));
        return finished;
    }
}
