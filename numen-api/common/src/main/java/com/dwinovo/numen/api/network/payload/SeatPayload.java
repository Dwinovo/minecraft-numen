package com.dwinovo.numen.api.network.payload;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.network.ClientPayloadSink;
import com.dwinovo.numen.api.network.Wire;
import com.dwinovo.numen.mcp.rpc.RpcException;
import com.dwinovo.numen.mcp.rpc.RpcMessage;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.io.IOException;
import java.util.function.Function;

/**
 * 座位上的一条 JSON-RPC 消息(请求、答复或通知),两个方向各一种种类、同一个记录类。主人的客户端上的大脑与服务端上的身体之间说的
 * 话全装在这一种包里;消息可以很长(程序的回执、客户端函数的答复),所以是 {@link Wire.Fragmentable},超过单包上限的由
 * {@code Fragments} 切片、对端拼回。
 *
 * <p>{@code id} 是这一条所在方向的通道 id({@link #TO_SERVER}、{@link #TO_CLIENT}),跟着包走。
 *
 * @param json 一条 JSON-RPC 消息的一行文本({@link RpcMessage#encode})
 */
public record SeatPayload(ResourceLocation id, String json) implements CustomPacketPayload, Wire.Fragmentable {

    public static final ResourceLocation TO_SERVER = new ResourceLocation(Constants.MOD_ID, "seat_to_server");
    public static final ResourceLocation TO_CLIENT = new ResourceLocation(Constants.MOD_ID, "seat_to_client");

    /** 这个方向上的通道 id。 */
    public static ResourceLocation idOf(Wire direction) {
        return direction == Wire.TO_SERVER ? TO_SERVER : TO_CLIENT;
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        Wire.writeText(buf, json);
    }

    /** 这个方向上的解码器。 */
    public static Function<FriendlyByteBuf, SeatPayload> decoderOf(Wire direction) {
        return buf -> new SeatPayload(idOf(direction), Wire.readText(buf));
    }

    /**
     * 一条消息装成这个方向上的包,发送之前量过:装不下一整条消息的上限({@link Wire#MESSAGE_BYTES})的不装。
     *
     * @throws com.dwinovo.numen.mcp.rpc.MessageTooBig 消息太长,送不出去;说明写给收到失败的那一方看
     */
    public static SeatPayload frame(Wire direction, RpcMessage message) throws IOException {
        SeatPayload payload = new SeatPayload(idOf(direction), message.encode());
        int size = Wire.size(payload);
        if (!direction.carries(size)) {
            throw new com.dwinovo.numen.mcp.rpc.MessageTooBig(direction.tooBigMessage("This message", size)
                    + ", so it was not sent. Ask for less of it at a time.");
        }
        return payload;
    }

    /**
     * 包里的那条消息。
     *
     * @throws RpcException 不是 JSON,或不是 JSON-RPC 的一条消息
     */
    public RpcMessage message() throws RpcException {
        return RpcMessage.decode(json);
    }

    /** Client main thread. */
    public static void handle(SeatPayload p) {
        ClientPayloadSink.seat.accept(p);
    }
}
