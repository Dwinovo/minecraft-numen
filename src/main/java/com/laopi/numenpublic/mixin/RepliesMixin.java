package com.laopi.numenpublic.mixin;

import com.dwinovo.numen.api.brain.CompanionLoops;
import com.dwinovo.numen.api.brain.Replies;
import com.laopi.numenpublic.PublicBot;
import com.laopi.numenpublic.PublicPanel;
import java.util.Set;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 公共 AI 的思考流 / 历史记录发给所有能看的玩家，而不是只发给（不存在的）主人。 */
@Mixin(value = Replies.class, remap = false)
public abstract class RepliesMixin {
	@Inject(method = "link", at = @At("HEAD"), cancellable = true)
	private static void numenPublic$broadcastLink(MinecraftServer server, UUID owner, CallbackInfoReturnable<CompanionLoops.Link> cir) {
		if (PublicBot.isOwner(owner)) {
			cir.setReturnValue(PublicPanel.broadcastLink(server));
		}
	}

	@Inject(method = "ready", at = @At("TAIL"))
	private static void numenPublic$snapshotOnReady(ServerPlayer player, Set<String> provided, CallbackInfo ci) {
		PublicPanel.sendSnapshot(player.level().getServer(), player);
	}

	@Inject(method = "history", at = @At("HEAD"), cancellable = true)
	private static void numenPublic$botHistory(ServerPlayer player, long requestId, String conversation, String cursor, int limit, CallbackInfo ci) {
		if (PublicPanel.history(player, requestId, conversation, cursor, limit)) {
			ci.cancel();
		}
	}
}
