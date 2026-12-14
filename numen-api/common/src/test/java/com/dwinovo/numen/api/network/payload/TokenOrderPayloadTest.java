package com.dwinovo.numen.api.network.payload;

import com.dwinovo.numen.api.network.payload.TokenOrderPayload.Order;
import com.dwinovo.numen.mcp.server.McpToken;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * {@code /numen token …} 解析好的每一种结果过线:发令人的客户端读回来的和服务端写出去的是同一个,一个字节不剩。
 */
@Tag("mc")
class TokenOrderPayloadTest {

    private static final UUID A = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID B = UUID.fromString("22222222-2222-2222-2222-222222222222");

    @Test
    void everyOrderComesBackAsItWasSent() {
        for (Order order : List.of(
                new Order.Create(McpToken.Role.BRAIN, List.of(), 0),
                new Order.Create(McpToken.Role.CHANNEL, List.of(A, B), 30),
                new Order.Mine(),
                new Order.Revoke("a1b2c3"))) {
            FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
            TokenOrderPayload.STREAM_CODEC.encode(buf, new TokenOrderPayload(order));

            assertEquals(order, TokenOrderPayload.STREAM_CODEC.decode(buf).order());
            assertEquals(0, buf.readableBytes(), "bytes left over after " + order);
        }
    }
}
