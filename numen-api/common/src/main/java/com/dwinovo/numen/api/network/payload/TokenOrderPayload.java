package com.dwinovo.numen.api.network.payload;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.mcp.server.McpToken;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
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

    public static final Type<TokenOrderPayload> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath(Constants.MOD_ID, "token_order"));

    public static final StreamCodec<FriendlyByteBuf, TokenOrderPayload> STREAM_CODEC =
            StreamCodec.of(TokenOrderPayload::write, TokenOrderPayload::read);

    private static final int CREATE = 0;
    private static final int MINE = 1;
    private static final int REVOKE = 2;

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    private static void write(FriendlyByteBuf buf, TokenOrderPayload p) {
        switch (p.order) {
            case Order.Create create -> {
                buf.writeByte(CREATE);
                buf.writeEnum(create.role());
                buf.writeVarInt(create.only().size());
                for (UUID id : create.only()) {
                    buf.writeUUID(id);
                }
                buf.writeVarInt(create.days());
            }
            case Order.Mine mine -> buf.writeByte(MINE);
            case Order.Revoke revoke -> {
                buf.writeByte(REVOKE);
                buf.writeUtf(revoke.id());
            }
        }
    }

    private static TokenOrderPayload read(FriendlyByteBuf buf) {
        int kind = buf.readByte();
        return new TokenOrderPayload(switch (kind) {
            case CREATE -> {
                McpToken.Role role = buf.readEnum(McpToken.Role.class);
                int n = buf.readVarInt();
                List<UUID> only = new ArrayList<>(n);
                for (int i = 0; i < n; i++) {
                    only.add(buf.readUUID());
                }
                yield new Order.Create(role, only, buf.readVarInt());
            }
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
