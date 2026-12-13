package com.dwinovo.numen.api.network.payload;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.entity.CompanionRegistry;
import com.dwinovo.numen.api.entity.Companions;
import com.dwinovo.numen.api.entity.CompanionOptions;
import com.dwinovo.numen.api.network.Wire;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.UUID;

/**
 * Client → Server:主人给一只同伴的一项设置选一个选项({@link com.dwinovo.numen.api.entity.CompanionOption})。
 * 只认她的主人;设置与选项必须是声明过的,否则什么也不改。改完立刻重推名册,界面按新的选择显示。
 * 设置记在名册里,不要求她此刻在世界里:下线的、被留在外面的同伴也能改。
 */
public record SetCompanionOptionPayload(UUID uuid, String option, String choice) implements CustomPacketPayload {

    public static final Type<SetCompanionOptionPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(Constants.MOD_ID, "set_companion_option"));

    public static final StreamCodec<ByteBuf, SetCompanionOptionPayload> STREAM_CODEC =
            StreamCodec.composite(
                    UUIDUtil.STREAM_CODEC, SetCompanionOptionPayload::uuid,
                    Wire.TO_SERVER.text(), SetCompanionOptionPayload::option,
                    Wire.TO_SERVER.text(), SetCompanionOptionPayload::choice,
                    SetCompanionOptionPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(SetCompanionOptionPayload p, ServerPlayer owner) {
        MinecraftServer server = ((ServerLevel) owner.level()).getServer();
        if (server == null || p.uuid() == null) return;
        CompanionRegistry.Entry entry = CompanionRegistry.get(server).find(p.uuid());
        if (entry == null || !entry.owner().equals(owner.getUUID())) {
            return;   // 不在名册上,或不是他的同伴
        }
        if (CompanionOptions.set(server, p.uuid(), p.option(), p.choice())) {
            Companions.syncRosterToOwner(server, owner);
        }
    }
}
