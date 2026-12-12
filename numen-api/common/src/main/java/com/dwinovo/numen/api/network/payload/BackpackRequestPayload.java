package com.dwinovo.numen.api.network.payload;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.entity.Backpacks;
import com.dwinovo.numen.api.entity.NumenPlayer;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

import java.util.UUID;

/**
 * Client → Server: the owner asked to open a companion's backpack from her pane. This side only checks she is in the
 * world and is the caller's; whether he can reach her and what opening does is {@link Backpacks#open}.
 */
public record BackpackRequestPayload(UUID uuid) implements CustomPacketPayload {

    public static final Type<BackpackRequestPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Constants.MOD_ID, "backpack_request"));

    public static final StreamCodec<ByteBuf, BackpackRequestPayload> STREAM_CODEC =
            StreamCodec.composite(UUIDUtil.STREAM_CODEC, BackpackRequestPayload::uuid, BackpackRequestPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    /** Server main thread. */
    public static void handle(BackpackRequestPayload p, ServerPlayer owner) {
        NumenPlayer her = NumenPlayer.findByUuid(owner.level().getServer(), p.uuid());
        if (her == null || !her.isOwnedByPlayer(owner.getUUID())) {
            return;
        }
        Backpacks.open(owner, her);
    }
}
