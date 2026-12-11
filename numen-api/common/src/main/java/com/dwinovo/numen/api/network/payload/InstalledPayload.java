package com.dwinovo.numen.api.network.payload;

import com.dwinovo.numen.api.Constants;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * "这个客户端装着 Numen"的凭据:配置阶段(进世界之前)的一个下行频道,<b>从不发包</b>。装着 Numen 的客户端启动时登记它,服务端在配置阶段
 * 看连上来的客户端登记了没有,没有就当场拒绝({@code INetworkChannel#requireOnClient})。协议版本不在这里对——那是进世界之后
 * {@link ServerHelloPayload} 与 {@link HelloPayload} 的事。
 */
public record InstalledPayload() implements CustomPacketPayload {

    public static final Type<InstalledPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Constants.MOD_ID, "installed"));

    public static final StreamCodec<ByteBuf, InstalledPayload> STREAM_CODEC =
            StreamCodec.unit(new InstalledPayload());

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
