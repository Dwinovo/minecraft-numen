package com.dwinovo.numen.api.network.payload;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.brain.SharedCompanions;
import com.dwinovo.numen.api.network.NumenPayload;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import java.util.UUID;

/** 只接受伙伴主人的公屏可见性设置。 */
public record SetPublicChatPayload(UUID uuid, boolean enabled) implements NumenPayload {
    public static final ResourceLocation ID = new ResourceLocation(Constants.MOD_ID, "set_public_chat");
    @Override public ResourceLocation id() { return ID; }
    @Override public void write(FriendlyByteBuf b) { b.writeUUID(uuid); b.writeBoolean(enabled); }
    public static SetPublicChatPayload read(FriendlyByteBuf b) { return new SetPublicChatPayload(b.readUUID(), b.readBoolean()); }
    public static void handle(SetPublicChatPayload p, ServerPlayer from) { SharedCompanions.setPublicChat(from, p.uuid(), p.enabled()); }
}
