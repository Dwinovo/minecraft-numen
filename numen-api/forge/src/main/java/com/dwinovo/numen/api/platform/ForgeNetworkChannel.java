package com.dwinovo.numen.api.platform;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.network.NumenPayload;
import com.dwinovo.numen.api.platform.services.INetworkChannel;
import io.netty.buffer.Unpooled;
import net.minecraft.network.Connection;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundCustomPayloadPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.event.EventNetworkChannel;
import org.apache.commons.lang3.tuple.Pair;

import java.util.HashMap;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Forge 1.20.1 implementation of {@link INetworkChannel}.
 *
 * <h2>One Forge channel per payload</h2>
 * Every payload id is its own {@link EventNetworkChannel}, so what goes on the wire is the same as on the other loaders: a custom
 * payload packet on the channel named by the payload's id, carrying the bytes {@code payload.write} produced. A client that is
 * not Forge (the end-to-end test's vanilla-protocol client) can therefore talk to it by registering the same channel names with
 * {@code minecraft:register}.
 *
 * <p>Channels are created when a payload is registered, which happens eagerly while the mod is constructed: Forge builds the
 * list of channels it announces to the other end from what exists by then.
 *
 * <h2>Threading</h2>
 * The listener runs on the network thread. Downlink payloads and uplink payloads registered {@link Execution#MAIN} hop to the
 * receiving side's main thread with {@link NetworkEvent.Context#enqueueWork} (server-main for C→S, client-main for S→C);
 * uplink payloads registered {@link Execution#NETWORK} run right there.
 *
 * <h2>Who may connect</h2>
 * Forge's login handshake compares channels, and each channel has two independent predicates: what the server accepts of the
 * client's version ({@code serverAcceptedVersions}) and what the client accepts of the server's ({@code clientAcceptedVersions}).
 * Every payload channel accepts anything in both, so it is optional: a client with Numen joins a server without it, and a client
 * without it is let through. {@link #requireOnClient} makes one channel required on the client side only, see there.
 */
public final class ForgeNetworkChannel implements INetworkChannel {

    private static final String PROTOCOL_VERSION = "1";

    private record C2S<T extends NumenPayload>(
            Function<FriendlyByteBuf, T> decoder,
            BiConsumer<T, ServerPlayer> handler,
            Execution execution) {}

    private final Map<ResourceLocation, EventNetworkChannel> channels = new HashMap<>();
    /** 下行的解码表:没有真网线的地方(GameTest 里扮主人客户端的连接)用它读下行的包,与客户端收包走同一张表。 */
    private final Map<ResourceLocation, Function<FriendlyByteBuf, ? extends NumenPayload>> downlinkDecoders = new HashMap<>();

    /** 对端的版本:什么都收,含对端根本没有这条频道(原版的、没装我们的)。频道默认是可选的。 */
    private static boolean acceptsAnything(String remote) {
        return true;
    }

    private EventNetworkChannel channel(ResourceLocation id) {
        return channels.computeIfAbsent(id, name -> NetworkRegistry.newEventChannel(
                name, () -> PROTOCOL_VERSION, ForgeNetworkChannel::acceptsAnything, ForgeNetworkChannel::acceptsAnything));
    }

    // ---- registration ----

    @Override
    public <T extends NumenPayload> void registerClientToServer(
            ResourceLocation id,
            Function<FriendlyByteBuf, T> decoder,
            BiConsumer<T, ServerPlayer> handler,
            Execution execution) {
        C2S<T> reg = new C2S<>(decoder, handler, execution);
        channel(id).addListener((NetworkEvent.ClientCustomPayloadEvent event) -> {
            NetworkEvent.Context context = event.getSource().get();
            ServerPlayer sender = context.getSender();
            if (sender == null) {
                return;   // not from a player in the game: not ours
            }
            receiveC2S(reg, event.getPayload(), context, sender);
            context.setPacketHandled(true);
        });
    }

    @Override
    public <T extends NumenPayload> void registerServerToClient(
            ResourceLocation id,
            Function<FriendlyByteBuf, T> decoder,
            Consumer<T> handler) {
        downlinkDecoders.put(id, decoder);
        channel(id).addListener((NetworkEvent.ServerCustomPayloadEvent event) -> {
            NetworkEvent.Context context = event.getSource().get();
            T payload = decoder.apply(event.getPayload());
            context.enqueueWork(() -> handler.accept(payload));
            context.setPacketHandled(true);
        });
    }

    private static <T extends NumenPayload> void receiveC2S(
            C2S<T> reg, FriendlyByteBuf data, NetworkEvent.Context context, ServerPlayer sender) {
        T payload = reg.decoder().apply(data);
        if (reg.execution() == Execution.NETWORK) {
            reg.handler().accept(payload, sender);
        } else {
            context.enqueueWork(() -> reg.handler().accept(payload, sender));
        }
    }

    // ---- sending ----

    @Override
    public void sendToServer(NumenPayload payload) {
        // Lazy class-load: Minecraft is client-only. Server JVM never reaches this call site.
        // 没连接就发不出去，而发包往往夹在一串清理中间（登出钩子），一报错就把
        // 后面的清理全截断了。警告并丢包：丢一个本来就发不出去的包无害，截断清理有害。
        // 不静默：真有人在错的时机发包，日志里看得到。
        var connection = net.minecraft.client.Minecraft.getInstance().getConnection();
        if (connection == null) {
            Constants.LOG.warn("[numen] no connection; dropped C2S packet {}", payload.id());
            return;
        }
        connection.send(packetOf(NetworkDirection.PLAY_TO_SERVER, payload));
    }

    @Override
    public void sendToPlayer(ServerPlayer player, NumenPayload payload) {
        player.connection.send(packetOf(NetworkDirection.PLAY_TO_CLIENT, payload));
    }

    private Packet<?> packetOf(NetworkDirection direction, NumenPayload payload) {
        if (!channels.containsKey(payload.id())) {
            throw new IllegalArgumentException(payload.id() + " is not registered");
        }
        return direction.buildPacket(Pair.of(serialise(payload), 0), payload.id()).getThis();
    }

    @Override
    public boolean canSend(ServerPlayer player, ResourceLocation id) {
        return channel(id).isRemotePresent(player.connection.connection);
    }

    // ---- the client must have Numen ----

    /**
     * 凭据是一条只有"在场"这个意思的频道,拒绝由 Forge 自己的登录握手做:服务端这一半({@code serverAcceptedVersions})只认我们的版本串,
     * 对端没有这条频道({@link NetworkRegistry#ABSENT})或是原版客户端({@link NetworkRegistry#ACCEPTVANILLA})都不过,握手就把连接断开;
     * 客户端这一半({@code clientAcceptedVersions})什么都收,装着我们的客户端照样进没装我们的服务器。所以 {@code refusal} 在这一版
     * 用不上:断开时说话的是 Forge 的握手。协议版本对不对不在这里判,见 common 的 Hello。
     */
    @Override
    public void requireOnClient(ResourceLocation proof, Supplier<Component> refusal) {
        channels.computeIfAbsent(proof, name -> NetworkRegistry.newEventChannel(
                name, () -> PROTOCOL_VERSION, ForgeNetworkChannel::acceptsAnything, PROTOCOL_VERSION::equals));
    }

    /**
     * 下行的一个包里装的 Numen 载荷;不是我们的频道发的就是 null。没有真网线的地方(GameTest 里扮主人客户端的连接)用它读下行的包。
     */
    public NumenPayload payloadOf(Packet<?> packet) {
        if (!(packet instanceof ClientboundCustomPayloadPacket custom)) {
            return null;
        }
        Function<FriendlyByteBuf, ? extends NumenPayload> decoder = downlinkDecoders.get(custom.getIdentifier());
        return decoder == null ? null : decoder.apply(new FriendlyByteBuf(custom.getData().copy()));
    }

    // ---- (de)serialisation ----

    private static FriendlyByteBuf serialise(NumenPayload payload) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        payload.write(buf);
        return buf;
    }
}
