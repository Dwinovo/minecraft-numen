package com.dwinovo.numen.api.network.payload;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.network.*;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import java.util.UUID;

/** 权限过滤后的共享会话快照,不包含原始 Feed。 */
public record SharedViewPayload(UUID uuid, JsonObject view) implements NumenPayload, Wire.Fragmentable {
    public static final ResourceLocation ID=new ResourceLocation(Constants.MOD_ID,"shared_view");
    public ResourceLocation id(){return ID;}
    public void write(FriendlyByteBuf b){b.writeUUID(uuid); Wire.writeText(b,view.toString());}
    public static SharedViewPayload read(FriendlyByteBuf b){return new SharedViewPayload(b.readUUID(),JsonParser.parseString(Wire.readText(b)).getAsJsonObject());}
    public static void handle(SharedViewPayload p){ClientPayloadSink.sharedView.accept(p);}
}
