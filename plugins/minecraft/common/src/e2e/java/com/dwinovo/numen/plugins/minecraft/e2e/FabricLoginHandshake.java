package com.dwinovo.numen.plugins.minecraft.e2e;

import com.github.steveice10.mc.protocol.packet.login.clientbound.ClientboundCustomQueryPacket;
import com.github.steveice10.mc.protocol.packet.login.serverbound.ServerboundCustomQueryPacket;

import java.util.List;

/**
 * Fabric 的登录阶段:服务端就某个频道发来一条查询,装着这个频道的客户端回一个空载荷("我有"),没有的回"不理解"(没有载荷),
 * 服务端对"不理解"当场断开,话是它自己说的。
 */
final class FabricLoginHandshake implements LoginHandshake {

    private final List<String> channels;

    FabricLoginHandshake(List<String> channels) {
        this.channels = channels;
    }

    @Override
    public ServerboundCustomQueryPacket answer(ClientboundCustomQueryPacket query) {
        return new ServerboundCustomQueryPacket(query.getMessageId(), channels.contains(query.getChannel()) ? new byte[0] : null);
    }
}
