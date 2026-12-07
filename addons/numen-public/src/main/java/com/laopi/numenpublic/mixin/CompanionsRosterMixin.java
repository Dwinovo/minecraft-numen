package com.laopi.numenpublic.mixin;

import com.dwinovo.numen.api.entity.Companions;
import com.dwinovo.numen.api.network.NumenNetwork;
import com.laopi.numenpublic.PublicPanel;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** 每个玩家收到的伙伴名册里都带上公共 AI。 */
@Mixin(value = Companions.class, remap = false)
public abstract class CompanionsRosterMixin {
	@Redirect(
		method = "syncRosterToOwner",
		at = @At(
			value = "INVOKE",
			target = "Lcom/dwinovo/numen/api/network/NumenNetwork;sendToPlayer(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/network/protocol/common/custom/CustomPacketPayload;)V"
		)
	)
	private static void numenPublic$withBot(ServerPlayer player, CustomPacketPayload payload) {
		NumenNetwork.sendToPlayer(player, PublicPanel.withBot(player, payload));
	}
}
