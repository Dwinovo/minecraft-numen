package com.dwinovo.numen.api.network.payload;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.entity.Backpacks;
import com.dwinovo.numen.api.entity.NumenPlayer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

import java.util.UUID;

/**
 * Client → Server: the owner asked to open a companion's backpack from her pane. This side only checks she is in the
 * world and is the caller's; whether he can reach her and what opening does is {@link Backpacks#open}.
 */
public record BackpackRequestPayload(UUID uuid) implements CustomPacketPayload {

    public static final ResourceLocation ID = new ResourceLocation(Constants.MOD_ID, "backpack_request");

    @Override
    public ResourceLocation id() {
        return ID;
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeUUID(uuid);
    }

    public static BackpackRequestPayload read(FriendlyByteBuf buf) {
        return new BackpackRequestPayload(buf.readUUID());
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
