package com.dwinovo.numen.api.platform;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.platform.services.INetworkChannel;
import io.netty.util.AttributeKey;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundPingPacket;
import net.minecraft.network.protocol.common.ServerboundPongPacket;
import net.minecraft.server.network.ConfigurationTask;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.minecraftforge.network.NetworkContext;
import net.minecraftforge.network.config.ConfigurationTaskContext;

import java.util.function.Consumer;

/**
 * 配置阶段的一步:问连上来的客户端有没有装 Numen({@link INetworkChannel#requireOnClient}),没有就断开,断开时说我们自己的话。
 *
 * <p>对端的频道表在 {@link NetworkContext#getRemoteChannels()} 里,是对端发来的 {@code minecraft:register} 一条条填进去的。
 * 装着我们的 Forge 客户端在 Forge 自己的几步里就报完了;原版协议的客户端(端到端测试的机器人)要等到服务端品牌到了才报。
 * 这一步排在原版那些步骤之后(见 {@code ConfigurationProofMixin}),先给客户端发一个 ping:对端按序处理,pong 回来时
 * 它此前发的 register 都已经到了,这时再看频道表,不靠等多久。
 */
public final class ClientProofTask implements ConfigurationTask {

    private static final Type TYPE = new Type(Constants.MOD_ID + ":client_proof");
    /** 这条连接上正在等 pong 的这一步;pong 来了取走。 */
    private static final AttributeKey<ClientProofTask> WAITING = AttributeKey.valueOf(Constants.MOD_ID + ":client_proof");
    /** 配置阶段只有这一处发 ping,id 取什么都行。 */
    private static final int PING_ID = 0x4e554d;

    private final Connection connection;
    private ConfigurationTaskContext context;

    public ClientProofTask(Connection connection) {
        this.connection = connection;
    }

    /** 有没有必装的要求:没有就不必多这一问一答。 */
    public static boolean required() {
        return ((ForgeNetworkChannel) Services.network()).requiresClient();
    }

    @Override
    public void start(ConfigurationTaskContext context) {
        this.context = context;
        connection.channel().attr(WAITING).set(this);
        context.send(new ClientboundPingPacket(PING_ID));
    }

    @Override
    public void start(Consumer<Packet<?>> send) {
        throw new IllegalStateException("Forge starts configuration tasks with a ConfigurationTaskContext");
    }

    @Override
    public Type type() {
        return TYPE;
    }

    /** 客户端的 pong 到了(服务端主线程):频道表齐了,有凭据就放行下一步,没有就断开。 */
    public static void answered(ServerCommonPacketListenerImpl listener, Connection connection, ServerboundPongPacket pong) {
        if (pong.getId() != PING_ID) {
            return;
        }
        ClientProofTask waiting = connection.channel().attr(WAITING).getAndSet(null);
        if (waiting == null) {
            return;
        }
        Component refusal = ((ForgeNetworkChannel) Services.network())
                .refusalFor(NetworkContext.get(connection).getRemoteChannels());
        if (refusal != null) {
            listener.disconnect(refusal);
        } else {
            waiting.context.finish(TYPE);
        }
    }
}
