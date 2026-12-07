package com.dwinovo.numen.api.mixin.inject;

import com.dwinovo.numen.api.publicbot.client.BotInventoryClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.MenuType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 服务端标记过的 6 行箱子界面（公共 AI 背包）换成自绘界面；其他箱子不受影响。 */
@Mixin(value = MenuScreens.class, remap = false)
public abstract class MenuScreensMixin {
	@Inject(method = "create", at = @At("HEAD"), cancellable = true)
	private static void numen$botInventory(MenuType<?> type, Minecraft minecraft, int containerId, Component title, CallbackInfo ci) {
		if (type == MenuType.GENERIC_9x6 && BotInventoryClient.open(minecraft, containerId, title)) {
			ci.cancel();
		}
	}
}
