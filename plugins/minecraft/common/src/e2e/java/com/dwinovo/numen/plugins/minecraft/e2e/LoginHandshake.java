package com.dwinovo.numen.plugins.minecraft.e2e;

import com.github.steveice10.mc.protocol.packet.handshake.serverbound.ClientIntentionPacket;
import com.github.steveice10.mc.protocol.packet.login.clientbound.ClientboundCustomQueryPacket;
import com.github.steveice10.mc.protocol.packet.login.serverbound.ServerboundCustomQueryPacket;
import net.kyori.adventure.text.Component;

import java.util.List;
import java.util.Set;

/**
 * 无头客户端在登录阶段怎么表现成"装着这些频道的模组客户端":各加载器的服务端在登录阶段问对端有什么、不对就拒绝,问法不同,
 * 一个实现一种。哪一种由平台的 e2e 配置给({@link Spec#platform()}),Bot 不去猜服务端是什么加载器。
 */
interface LoginHandshake {

    /** 开场的握手包:有的加载器在主机名里带一个标记,让服务端按"模组客户端"对待。 */
    default ClientIntentionPacket intention(ClientIntentionPacket vanilla) {
        return vanilla;
    }

    /** 服务端在登录阶段发来的查询的回复;{@code null} 是不回(这一条不要回复)。 */
    ServerboundCustomQueryPacket answer(ClientboundCustomQueryPacket query);

    /** 服务端拒绝时在这一层说的话(它不是以断开包的形式送来的):没有就是 {@code null}。 */
    default Component refusal() {
        return null;
    }

    /** 服务端点名说"对不上"的频道。 */
    default Set<String> rejectedChannels() {
        return Set.of();
    }

    /** 收到的包读不通时,这个错是这种握手本来就会带来的、可以略过的。 */
    default boolean tolerates(Throwable cause) {
        return false;
    }

    static LoginHandshake of(String platform, List<String> channels) {
        return switch (platform) {
            case "forge" -> new ForgeLoginHandshake(channels);
            case "fabric" -> new FabricLoginHandshake(channels);
            default -> throw new IllegalStateException("没有 " + platform + " 的登录握手");
        };
    }
}
