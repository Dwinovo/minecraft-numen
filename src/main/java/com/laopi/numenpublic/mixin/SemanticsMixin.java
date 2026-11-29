package com.laopi.numenpublic.mixin;

import com.dwinovo.numen.pathing.world.Semantics;
import com.laopi.numenpublic.PublicConfig;
import net.minecraft.world.level.block.FarmlandBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * numen 把耕地（FarmlandBlock）和海绵蛋标成 FRAGILE：只要“从高处落到它上面”就判 TRAMPLES 拒绝，
 * 所以 bot 宁可绕远也不肯跨过农田。这里按配置把耕地的 FRAGILE 位去掉（海龟蛋仍然保护）。
 * 副作用：bot 会真的踩坏耕地、踩掉上面的作物。
 */
@Mixin(value = Semantics.class, remap = false)
public abstract class SemanticsMixin {
	@Inject(method = "stateKinds", at = @At("RETURN"), cancellable = true)
	private static void numenPublic$farmlandIsWalkable(BlockState state, CallbackInfoReturnable<Integer> cir) {
		if (PublicConfig.get().botAvoidsFarmland) {
			return;
		}
		if (state.getBlock() instanceof FarmlandBlock) {
			cir.setReturnValue(cir.getReturnValueI() & ~Semantics.bit(Semantics.Kind.FRAGILE));
		}
	}
}
