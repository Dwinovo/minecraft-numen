package com.laopi.numenpublic.mixin;

import com.dwinovo.numen.api.network.payload.RequestStatePayload;
import com.laopi.numenpublic.PublicPanel;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 面板里查看公共 AI 的身体状态（原逻辑只给主人看）。 */
@Mixin(value = RequestStatePayload.class, remap = false)
public abstract class RequestStatePayloadMixin {
	@Inject(method = "handle", at = @At("HEAD"), cancellable = true)
	private static void numenPublic$botState(RequestStatePayload p, ServerPlayer player, CallbackInfo ci) {
		if (PublicPanel.state(player, p.uuid())) {
			ci.cancel();
		}
	}
}
