package com.dwinovo.numen.api.network.payload;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.brain.SharedCompanions;
import com.dwinovo.numen.api.network.NumenPayload;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

import java.util.UUID;

public record SharedSayPayload(UUID uuid, String text, String nonce) implements NumenPayload {
    public SharedSayPayload(UUID uuid,String text) { this(uuid,text,UUID.randomUUID().toString()); }
    public static final int MAX_TEXT = 4096;
    public static final ResourceLocation ID = new ResourceLocation(Constants.MOD_ID, "shared_say");

    @Override
    public ResourceLocation id() {
        return ID;
    }

    @Override
    public void write(FriendlyByteBuf b) {
        b.writeUUID(uuid);
        b.writeUtf(text, MAX_TEXT);
        b.writeUtf(nonce,64);
    }

    public static SharedSayPayload read(FriendlyByteBuf b) {
        return new SharedSayPayload(b.readUUID(), b.readUtf(MAX_TEXT),b.readUtf(64));
    }

    public static void handle(SharedSayPayload p, ServerPlayer from) {
        SharedCompanions.say(from, p.uuid(), p.text(),p.nonce());
    }
}
