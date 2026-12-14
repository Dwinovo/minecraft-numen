package com.dwinovo.numen.api.network.payload;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.mcp.server.McpToken;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.List;
import java.util.UUID;

/**
 * Server → Client:{@code /numen token …} 的那一步交给发令人自己的客户端做。令牌库在主人的电脑上,明文只在那里出现;
 * 服务端只解析这一行(哪种身份、管哪几只、几天),把解析好的结果送回发令人。
 */
public record TokenOrderPayload(Order order) implements CustomPacketPayload {

    /** 对令牌库做的一件事。 */
    public sealed interface Order {

        /**
         * 发一张。
         *
         * @param only 只管这几只;空表 = 名下全部(包括以后召唤的)
         * @param days 几天后过期;0 = 不过期
         */
        record Create(McpToken.Role role, List<UUID> only, int days) implements Order {

            public Create {
                only = List.copyOf(only);
            }
        }

        /** 列出发令人的令牌。 */
        record Mine() implements Order {}

        /** 作废一张。 */
        record Revoke(String id) implements Order {}
    }

    public static final ResourceLocation ID = new ResourceLocation(Constants.MOD_ID, "token_order");

    private static final int CREATE = 0;
    private static final int MINE = 1;
    private static final int REVOKE = 2;

    @Override
    public ResourceLocation id() {
        return ID;
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        if (order instanceof Order.Create create) {
            buf.writeByte(CREATE);
            buf.writeEnum(create.role());
            buf.writeCollection(create.only(), (b, id) -> b.writeUUID(id));
            buf.writeVarInt(create.days());
        } else if (order instanceof Order.Revoke revoke) {
            buf.writeByte(REVOKE);
            buf.writeUtf(revoke.id());
        } else {
            buf.writeByte(MINE);
        }
    }

    public static TokenOrderPayload read(FriendlyByteBuf buf) {
        int kind = buf.readByte();
        return new TokenOrderPayload(switch (kind) {
            case CREATE -> new Order.Create(buf.readEnum(McpToken.Role.class), buf.readList(b -> b.readUUID()),
                    buf.readVarInt());
            case MINE -> new Order.Mine();
            case REVOKE -> new Order.Revoke(buf.readUtf());
            default -> throw new IllegalArgumentException("unknown token order " + kind);
        });
    }

    /** Client-side handler. Runs on the client main thread (network layer arranges that). */
    public static void handle(TokenOrderPayload p) {
        com.dwinovo.numen.api.network.ClientPayloadSink.tokenOrder.accept(p);
    }
}
