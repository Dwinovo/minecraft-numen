package com.dwinovo.numen.api.network.payload;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.brain.SharedCompanions;
import com.dwinovo.numen.api.network.NumenPayload;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import java.util.UUID;

/** 只接受按钮操作。请求编号不授予身份,所有者由连接与注册表确认。 */
public record SharedControlPayload(UUID uuid,String request,int action) implements NumenPayload {
    public static final int APPROVE=1, DENY=2, HISTORY=3, CANCEL=4;
    public static final ResourceLocation ID=new ResourceLocation(Constants.MOD_ID,"shared_control");
    public ResourceLocation id(){return ID;}
    public void write(FriendlyByteBuf b){b.writeUUID(uuid); b.writeUtf(request,64); b.writeVarInt(action);}
    public static SharedControlPayload read(FriendlyByteBuf b){return new SharedControlPayload(b.readUUID(),b.readUtf(64),b.readVarInt());}
    public static void handle(SharedControlPayload p,ServerPlayer from){SharedCompanions.control(from,p.uuid,p.request,p.action);}
}
