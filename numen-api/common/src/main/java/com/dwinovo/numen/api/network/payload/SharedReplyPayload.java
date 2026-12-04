package com.dwinovo.numen.api.network.payload;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.network.NumenPayload;
import com.dwinovo.numen.api.network.Wire;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

/** 仅发送共享交流的回复正文,绝不转发主人的 Feed、工具参数或思考。 */
public record SharedReplyPayload(UUID uuid, String name, String text) implements NumenPayload, Wire.Fragmentable {
    public static final ResourceLocation ID = new ResourceLocation(Constants.MOD_ID, "shared_reply");

    @Override
    public ResourceLocation id() {
        return ID;
    }

    @Override
    public void write(FriendlyByteBuf b) {
        b.writeUUID(uuid);
        Wire.writeText(b, name);
        Wire.writeText(b, text);
    }

    public static SharedReplyPayload read(FriendlyByteBuf b) {
        return new SharedReplyPayload(b.readUUID(), Wire.readText(b), Wire.readText(b));
    }

    public static void handle(SharedReplyPayload p) {
        com.dwinovo.numen.api.network.ClientPayloadSink.sharedReply.accept(p);
    }
}
