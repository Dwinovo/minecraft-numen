package com.laopi.numenpublic.mixin;

import com.dwinovo.numen.api.brain.OwnerInput;
import com.dwinovo.numen.api.brain.OwnerInputs;
import com.dwinovo.numen.api.brain.Venue;
import com.laopi.numenpublic.PublicPanel;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 面板里对公共 AI 的输入：numen 原逻辑会因“不是你的伙伴”拒绝，这里改成转交公共 AI。 */
@Mixin(value = OwnerInputs.class, remap = false)
public abstract class OwnerInputsMixin {
	@Inject(
		method = "handle(Lnet/minecraft/server/MinecraftServer;Ljava/util/UUID;Lcom/dwinovo/numen/api/brain/OwnerInput;Lcom/dwinovo/numen/api/brain/Venue;)Lcom/dwinovo/numen/api/brain/OwnerInputs$Applied;",
		at = @At("HEAD"),
		cancellable = true
	)
	private static void numenPublic$routeToBot(MinecraftServer server, UUID owner, OwnerInput input, Venue venue,
		CallbackInfoReturnable<OwnerInputs.Applied> cir) {
		if (PublicPanel.route(server, owner, input)) {
			cir.setReturnValue(new OwnerInputs.Applied(null, false));
		}
	}
}
