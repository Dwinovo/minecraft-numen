package com.laopi.numenpublic.mixin;

import com.dwinovo.numen.api.entity.Companions;
import com.dwinovo.numen.api.entity.SummonSetup;
import com.laopi.numenpublic.NumenPublic;
import com.laopi.numenpublic.PublicConfig;
import java.util.function.Consumer;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 只保留一个公共 AI：非 OP 不能再召唤个人伙伴（命令和客户端面板都走 summonFor）。 */
@Mixin(value = Companions.class, remap = false)
public abstract class CompanionsSummonForMixin {
	@Inject(method = "summonFor", at = @At("HEAD"), cancellable = true)
	private static void numenPublic$onlyOps(ServerPlayer owner, String name, SummonSetup setup, Consumer<Companions.Summoned> then,
		CallbackInfoReturnable<Boolean> cir) {
		if (PublicConfig.get().allowPersonalCompanions || NumenPublic.isGameMaster(owner)) {
			return;
		}
		then.accept(new Companions.Summoned(null, Component.literal("本服只有一个公共 AI，直接在公屏说话就能和它互动；右键它可以打开背包。")));
		cir.setReturnValue(false);
	}
}
