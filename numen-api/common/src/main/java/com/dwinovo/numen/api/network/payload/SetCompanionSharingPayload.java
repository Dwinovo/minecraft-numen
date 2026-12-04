package com.dwinovo.numen.api.network.payload;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.brain.SharedCompanions;
import com.dwinovo.numen.api.network.NumenPayload;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

import java.util.UUID;

public record SetCompanionSharingPayload(UUID uuid, boolean shared) implements NumenPayload {
    public static final ResourceLocation ID = new ResourceLocation(Constants.MOD_ID, "set_companion_sharing");

    @Override
    public ResourceLocation id() {
        return ID;
    }

    @Override
    public void write(FriendlyByteBuf b) {
        b.writeUUID(uuid);
        b.writeBoolean(shared);
    }

    public static SetCompanionSharingPayload read(FriendlyByteBuf b) {
        return new SetCompanionSharingPayload(b.readUUID(), b.readBoolean());
    }

    public static void handle(SetCompanionSharingPayload p, ServerPlayer from) {
        SharedCompanions.setShared(from, p.uuid(), p.shared());
    }
}
