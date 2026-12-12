package com.dwinovo.numen.api.platform;

import com.dwinovo.numen.api.platform.services.INetworkChannel;
import net.fabricmc.api.EnvType;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerConfigurationConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerConfigurationNetworking;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Fabric implementation of {@link INetworkChannel}. Both C→S and S→C use
 * Fabric's {@code PayloadTypeRegistry}; the handler registration is split
 * across {@code ServerPlayNetworking} (server-side, available everywhere)
 * and {@code ClientPlayNetworking} (client-side only, lazy-loaded via a
 * side check).
 *
 * <h2>Lazy client-class loading</h2>
 * {@code ClientPlayNetworking} is a {@code @ClientOnly}-marked Fabric class.
 * Referencing it from common code on a dedicated server would throw at
 * class-load time. We guard the reference behind a {@link FabricLoader}
 * environment check and put the actual call in a separate static method,
 * so the JVM only loads {@code ClientPlayNetworking} when the runtime is
 * a client.
 */
public final class FabricNetworkChannel implements INetworkChannel {

    @Override
    public <T extends CustomPacketPayload> void registerClientToServer(
            CustomPacketPayload.Type<T> type,
            StreamCodec<? super RegistryFriendlyByteBuf, T> codec,
            BiConsumer<T, ServerPlayer> handler,
            Execution execution) {
        PayloadTypeRegistry.serverboundPlay().register(type, codec);
        // Fabric 的网络 API 在服务端主线程上调接收器(见其 ServerPlayNetworkAddon.receive),拿不到连接自己的线程:
        // NETWORK 就是直接调;MAIN 在当前不是主线程时才切回去(别的版本的 API 若在网络线程上调)。
        ServerPlayNetworking.registerGlobalReceiver(type, (payload, context) -> {
            MinecraftServer server = context.server();
            ServerPlayer player = context.player();
            if (execution == Execution.NETWORK || server.isSameThread()) {
                handler.accept(payload, player);
            } else {
                server.execute(() -> handler.accept(payload, player));
            }
        });
    }

    @Override
    public void sendToServer(CustomPacketPayload payload) {
        // Lazy class-load: ClientPlayNetworking is client-only.
        // Server JVM never reaches this call site.
        // 没连接就发不出去，而发包往往夹在一串清理中间（登出钩子），一报错就把
        // 后面的清理全截断了。警告并丢包：丢一个本来就发不出去的包无害，截断清理有害。
        // 不静默：真有人在错的时机发包，日志里看得到。
        if (net.minecraft.client.Minecraft.getInstance().getConnection() == null) {
            com.dwinovo.numen.api.Constants.LOG.warn("[numen] no connection; dropped C2S packet {}", payload.type().id());
            return;
        }
        net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.send(payload);
    }

    @Override
    public <T extends CustomPacketPayload> void registerServerToClient(
            CustomPacketPayload.Type<T> type,
            StreamCodec<? super RegistryFriendlyByteBuf, T> codec,
            Consumer<T> handler) {
        PayloadTypeRegistry.clientboundPlay().register(type, codec);
        if (FabricLoader.getInstance().getEnvironmentType() == EnvType.CLIENT) {
            registerClientReceiverImpl(type, handler);
        }
    }

    /** Isolated for lazy class-load — runs only on a client environment. */
    private static <T extends CustomPacketPayload> void registerClientReceiverImpl(
            CustomPacketPayload.Type<T> type, Consumer<T> handler) {
        net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.registerGlobalReceiver(
                type, (payload, context) -> {
                    // 接收器已经在客户端主线程上、按包到达的次序被调(见 Fabric 的 ClientPlayNetworkAddon.receive)时直接处理:
                    // 这时再 execute 一次会排到队尾,落在紧跟着发来的原版包后面(开容器的包后面跟着的格子内容就对不上容器了)。
                    // 别的版本的 API 若在网络线程上调,才切回主线程。
                    var client = context.client();
                    if (client.isSameThread()) {
                        handler.accept(payload);
                    } else {
                        client.execute(() -> handler.accept(payload));
                    }
                });
    }

    @Override
    public void sendToPlayer(ServerPlayer player, CustomPacketPayload payload) {
        ServerPlayNetworking.send(player, payload);
    }

    @Override
    public boolean canSend(ServerPlayer player, CustomPacketPayload.Type<?> type) {
        return ServerPlayNetworking.canSend(player, type);
    }

    /**
     * Fabric 配置阶段的做法({@code ServerConfigurationConnectionEvents.CONFIGURE} 的文档就是这个例子):两端把凭据登记成配置阶段的
     * 下行类型,客户端再给它挂一个接收器——客户端进配置阶段时把自己收得了的频道报给服务端,凭据就在里面;服务端问
     * {@code ServerConfigurationNetworking.canSend},没有就断开。
     */
    @Override
    public <T extends CustomPacketPayload> void requireOnClient(CustomPacketPayload.Type<T> proof,
                                                                StreamCodec<? super FriendlyByteBuf, T> codec,
                                                                Supplier<Component> refusal) {
        PayloadTypeRegistry.clientboundConfiguration().register(proof, codec);
        if (FabricLoader.getInstance().getEnvironmentType() == EnvType.CLIENT) {
            registerClientProofImpl(proof);
        }
        ServerConfigurationConnectionEvents.CONFIGURE.register((handler, server) -> {
            if (!ServerConfigurationNetworking.canSend(handler, proof)) {
                handler.disconnect(refusal.get());
            }
        });
    }

    /** Isolated for lazy class-load — runs only on a client environment. */
    private static <T extends CustomPacketPayload> void registerClientProofImpl(CustomPacketPayload.Type<T> proof) {
        net.fabricmc.fabric.api.client.networking.v1.ClientConfigurationNetworking.registerGlobalReceiver(
                proof, (payload, context) -> {});
    }
}
