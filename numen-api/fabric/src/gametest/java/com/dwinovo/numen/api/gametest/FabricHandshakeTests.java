package com.dwinovo.numen.api.gametest;

import com.dwinovo.numen.api.data.ModLanguageData.Keys;
import com.dwinovo.numen.api.network.payload.InstalledPayload;
import io.netty.buffer.Unpooled;
import java.util.function.Predicate;
import net.fabricmc.fabric.impl.networking.PacketCallbackListener;
import net.fabricmc.fabric.impl.networking.server.ServerLoginNetworkAddon;
import net.fabricmc.fabric.impl.networking.server.ServerNetworkingImpl;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.login.ClientboundCustomQueryPacket;
import net.minecraft.network.protocol.login.ServerboundCustomQueryPacket;
import net.minecraft.server.network.ServerLoginPacketListenerImpl;

/**
 * 客户端必装,在登录阶段问。服务端在 Fabric 的登录查询开始时向连上来的客户端发一条查询并扣住放行;客户端"不理解"(没装我们的)就被
 * 断开,话里说要装哪一版;回了载荷的(装着我们的)放行。连接是 {@link OwnerLine},没有真客户端:回复由这里直接交给 Fabric 的登录
 * 处理(与真包进来走同一个入口),发出去的查询也替连接交给 Fabric 登记(真连接发包时 Fabric 自己登记)。
 */
public final class FabricHandshakeTests {

    @GameTest(template = "numen:floor16", batch = "numen_client_required")
    public void a_client_without_numen_is_refused_while_logging_in(GameTestHelper helper) {
        OwnerLine vanilla = new OwnerLine(false);
        var addon = asked(helper, vanilla);

        addon.handle(new ServerboundCustomQueryPacket(ours(vanilla).getTransactionId(), null));

        helper.assertTrue(vanilla.disconnects.size() == 1
                        && vanilla.disconnects.peek().getContents() instanceof TranslatableContents said
                        && said.getKey().equals(Keys.CLIENT_REQUIRED),
                "a client without Numen was not refused with the reason: " + vanilla.disconnects);
        helper.succeed();
    }

    @GameTest(template = "numen:floor16", batch = "numen_client_required")
    public void a_client_with_numen_is_let_in(GameTestHelper helper) {
        OwnerLine installed = new OwnerLine(false);
        var addon = asked(helper, installed);

        addon.handle(new ServerboundCustomQueryPacket(ours(installed).getTransactionId(),
                new FriendlyByteBuf(Unpooled.buffer())));
        // 别的模组同时问的几条:没装它们的客户端回"不理解"
        installed.queries.stream().filter(OWN.negate())
                .forEach(other -> addon.handle(new ServerboundCustomQueryPacket(other.getTransactionId(), null)));

        helper.assertTrue(installed.disconnects.isEmpty(), "a client with Numen was refused: " + installed.disconnects);
        helper.assertTrue(addon.queryTick(), "the login was not let go for a client with Numen");
        helper.succeed();
    }

    /** 登录查询开始:服务端发出查询,Fabric 扣住放行;检查里面有我们的那一条(别的模组也会在这时问)。 */
    private static ServerLoginNetworkAddon asked(GameTestHelper helper, OwnerLine line) {
        var listener = new ServerLoginPacketListenerImpl(helper.getLevel().getServer(), line);
        var addon = ServerNetworkingImpl.getAddon(listener);
        addon.queryTick();
        helper.assertTrue(line.queries.stream().filter(OWN).count() == 1,
                "the login did not ask for the credential: " + line.queries);
        line.queries.forEach(((PacketCallbackListener) listener)::sent);
        helper.assertTrue(!addon.queryTick(), "the login was not held until the answer");
        return addon;
    }

    private static ClientboundCustomQueryPacket ours(OwnerLine line) {
        return line.queries.stream().filter(OWN).findFirst().orElseThrow();
    }

    private static final Predicate<ClientboundCustomQueryPacket> OWN = query -> query.getIdentifier().equals(InstalledPayload.ID);
}
