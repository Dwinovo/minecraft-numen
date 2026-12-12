package com.dwinovo.numen.api.network.payload;

import com.dwinovo.numen.api.Constants;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Server → Client: a companion's backpack was opened for this player, the way vanilla announces a horse's inventory.
 * The client builds its side of the container under {@code containerId} for the companion with this entity id; the
 * contents follow through vanilla's container sync.
 */
public record BackpackOpenPayload(int containerId, int entityId) implements CustomPacketPayload {

    public static final ResourceLocation ID = new ResourceLocation(Constants.MOD_ID, "backpack_open");

    @Override
    public ResourceLocation id() {
        return ID;
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeVarInt(containerId);
        buf.writeVarInt(entityId);
    }

    public static BackpackOpenPayload read(FriendlyByteBuf buf) {
        return new BackpackOpenPayload(buf.readVarInt(), buf.readVarInt());
    }

    /** Client main thread. */
    public static void handle(BackpackOpenPayload p) {
        com.dwinovo.numen.api.network.ClientPayloadSink.backpack.accept(p);
    }
}
