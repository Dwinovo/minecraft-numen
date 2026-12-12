package com.dwinovo.numen.api.network.payload;

import com.dwinovo.numen.api.Constants;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Server → Client: a companion's backpack was opened for this player, the way vanilla announces a horse's inventory.
 * The client builds its side of the container under {@code containerId} for the companion with this entity id; the
 * contents follow through vanilla's container sync.
 */
public record BackpackOpenPayload(int containerId, int entityId) implements CustomPacketPayload {

    public static final Type<BackpackOpenPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Constants.MOD_ID, "backpack_open"));

    public static final StreamCodec<ByteBuf, BackpackOpenPayload> STREAM_CODEC =
            StreamCodec.composite(ByteBufCodecs.VAR_INT, BackpackOpenPayload::containerId,
                    ByteBufCodecs.VAR_INT, BackpackOpenPayload::entityId, BackpackOpenPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    /** Client main thread. */
    public static void handle(BackpackOpenPayload p) {
        com.dwinovo.numen.api.network.ClientPayloadSink.backpack.accept(p);
    }
}
