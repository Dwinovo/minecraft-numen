package com.laopi.numenpublic.mixin;

import com.dwinovo.numen.api.brain.OwnerPresence;
import com.laopi.numenpublic.PublicBot;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 虚拟主人永远“在场”，否则 numen 会因为主人不在线而让公共 AI 停摆（Hold.AWAY）。 */
@Mixin(value = OwnerPresence.class, remap = false)
public abstract class OwnerPresenceMixin {
	@Inject(method = "present", at = @At("HEAD"), cancellable = true)
	private static void numenPublic$alwaysPresent(MinecraftServer server, UUID owner, CallbackInfoReturnable<Boolean> cir) {
		if (PublicBot.isOwner(owner)) {
			cir.setReturnValue(true);
		}
	}
}
