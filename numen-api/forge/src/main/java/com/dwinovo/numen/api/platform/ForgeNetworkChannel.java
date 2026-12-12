package com.dwinovo.numen.api.platform;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.platform.services.INetworkChannel;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.common.custom.DiscardedPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.network.CustomPayloadEvent;
import net.minecraftforge.network.ChannelBuilder;
import net.minecraftforge.network.EventNetworkChannel;
import net.minecraftforge.network.NetworkContext;
import net.minecraftforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Forge 1.20.2 implementation of {@link INetworkChannel}.
 *
 * <h2>One Forge channel per payload</h2>
 * Every payload id is its own {@link EventNetworkChannel}, so what goes on the wire is the same as on the other loaders: a custom
 * payload packet on the channel named by the payload's id, carrying the bytes {@code payload.write} produced. A client that is
 * not Forge (the end-to-end test's vanilla-protocol client) can therefore talk to it by registering the same channel names with
 * {@code minecraft:register}.
 *
 * <p>Channels are created when a payload is registered, which happens eagerly while the mod is constructed — Forge builds the
 * list of channels it announces to the other end from what exists by then.
 *
 * <h2>Threading</h2>
 * The listener runs on the network thread. Downlink payloads and uplink payloads registered {@link Execution#MAIN} hop to the
 * receiving side's main thread with {@link CustomPayloadEvent.Context#enqueueWork} (server-main for C→S, client-main for S→C);
 * uplink payloads registered {@link Execution#NETWORK} run right there.
 *
 * <h2>Who may connect</h2>
 * Every channel is optional in Forge's negotiation, both ways: a client with Numen joins a server without it, and a client
 * without it (vanilla included) is let through Forge's handshake. That the server needs Numen on the client is asked in the
 * configuration phase instead ({@link #requireOnClient}), where the refusal can say what to install.
 */
public final class ForgeNetworkChannel implements INetworkChannel {

    private static final int PROTOCOL_VERSION = 1;

    private record C2S<T extends CustomPacketPayload>(
            Function<FriendlyByteBuf, T> decoder,
            BiConsumer<T, ServerPlayer> handler,
            Execution execution) {}

    private record Requirement(ResourceLocation proof, Supplier<Component> refusal) {}

    private final Map<ResourceLocation, EventNetworkChannel> channels = new HashMap<>();
    /** 下行的解码表:没有真网线的地方(GameTest 里扮主人客户端的连接)用它读下行的包,与客户端收包走同一张表。 */
    private final Map<ResourceLocation, Function<FriendlyByteBuf, ? extends CustomPacketPayload>> downlinkDecoders = new HashMap<>();
    /** 客户端必装的凭据,见 {@link #requireOnClient}。 */
    private final List<Requirement> requirements = new ArrayList<>();

    /** 全部可选:装着我们的客户端照样进得了没装的服务器,没装我们的客户端在 Forge 自己的握手里也不被拒(要不要在配置阶段问)。 */
    private EventNetworkChannel channel(ResourceLocation id) {
        return channels.computeIfAbsent(id, name -> ChannelBuilder.named(name)
                .networkProtocolVersion(PROTOCOL_VERSION)
                .optional()
                .eventNetworkChannel());
    }

    // ---- registration ----

    @Override
    public <T extends CustomPacketPayload> void registerClientToServer(
            ResourceLocation id,
            Function<FriendlyByteBuf, T> decoder,
            BiConsumer<T, ServerPlayer> handler,
            Execution execution) {
        C2S<T> reg = new C2S<>(decoder, handler, execution);
        channel(id).addListener((CustomPayloadEvent event) -> {
            ServerPlayer sender = event.getSource().getSender();
            if (sender == null) {
                return;   // not from a player in the game: not ours
            }
            receiveC2S(reg, event, sender);
            event.getSource().setPacketHandled(true);
        });
    }

    @Override
    public <T extends CustomPacketPayload> void registerServerToClient(
            ResourceLocation id,
            Function<FriendlyByteBuf, T> decoder,
            Consumer<T> handler) {
        downlinkDecoders.put(id, decoder);
        channel(id).addListener((CustomPayloadEvent event) -> {
            T payload = decoder.apply(event.getPayload());
            event.getSource().enqueueWork(() -> handler.accept(payload));
            event.getSource().setPacketHandled(true);
        });
    }

    private static <T extends CustomPacketPayload> void receiveC2S(C2S<T> reg, CustomPayloadEvent event, ServerPlayer sender) {
        T payload = reg.decoder().apply(event.getPayload());
        if (reg.execution() == Execution.NETWORK) {
            reg.handler().accept(payload, sender);
        } else {
            event.getSource().enqueueWork(() -> reg.handler().accept(payload, sender));
        }
    }

    // ---- sending ----

    @Override
    public void sendToServer(CustomPacketPayload payload) {
        // Lazy class-load: Minecraft is client-only. Server JVM never reaches this call site.
        // 没连接就发不出去，而发包往往夹在一串清理中间（登出钩子），一报错就把
        // 后面的清理全截断了。警告并丢包：丢一个本来就发不出去的包无害，截断清理有害。
        // 不静默：真有人在错的时机发包，日志里看得到。
        if (net.minecraft.client.Minecraft.getInstance().getConnection() == null) {
            Constants.LOG.warn("[numen] no connection; dropped C2S packet {}", payload.id());
            return;
        }
        channelOf(payload).send(serialise(payload), PacketDistributor.SERVER.noArg());
    }

    @Override
    public void sendToPlayer(ServerPlayer player, CustomPacketPayload payload) {
        channelOf(payload).send(serialise(payload), PacketDistributor.PLAYER.with(player));
    }

    private EventNetworkChannel channelOf(CustomPacketPayload payload) {
        EventNetworkChannel channel = channels.get(payload.id());
        if (channel == null) {
            throw new IllegalArgumentException(payload.id() + " is not registered");
        }
        return channel;
    }

    @Override
    public boolean canSend(ServerPlayer player, ResourceLocation id) {
        return NetworkContext.get(player.connection.getConnection()).getRemoteChannels().contains(id);
    }

    // ---- the client must have Numen ----

    /**
     * 凭据登记成一条 Forge 频道(两端都建),装着我们的客户端在配置阶段把自己的频道表报给服务端时,表里就有它;
     * 服务端在配置阶段问对端的频道表({@link #refusalFor},由 {@code ConfigurationProofMixin} 排的那一步调),没有就断开。
     */
    @Override
    public void requireOnClient(ResourceLocation proof, Supplier<Component> refusal) {
        channel(proof);
        requirements.add(new Requirement(proof, refusal));
    }

    /** 对端报来的频道表里缺了凭据,拒绝时说的话;齐了是 null。 */
    Component refusalFor(Set<ResourceLocation> remoteChannels) {
        for (Requirement r : requirements) {
            if (!remoteChannels.contains(r.proof())) {
                return r.refusal().get();
            }
        }
        return null;
    }

    boolean requiresClient() {
        return !requirements.isEmpty();
    }

    /**
     * 下行的一个包里装的 Numen 载荷;不是我们的频道发的就是 null。没有真网线的地方(GameTest 里扮主人客户端的连接)用它读下行的包。
     */
    public CustomPacketPayload payloadOf(Packet<?> packet) {
        if (!(packet instanceof ClientboundCustomPayloadPacket custom) || !(custom.payload() instanceof DiscardedPayload raw)) {
            return null;
        }
        Function<FriendlyByteBuf, ? extends CustomPacketPayload> decoder = downlinkDecoders.get(raw.id());
        return decoder == null ? null : decoder.apply(new FriendlyByteBuf(raw.data().duplicate()));
    }

    // ---- (de)serialisation ----

    private static FriendlyByteBuf serialise(CustomPacketPayload payload) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        payload.write(buf);
        return buf;
    }
}
