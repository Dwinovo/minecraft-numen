package com.laopi.numenpublic.client;

import com.laopi.numenpublic.OpenBotInventoryPayload;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

/** 客户端入口：只负责把公共 AI 的背包换成自绘界面，不依赖 numen。 */
public final class NumenPublicClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		ClientPlayNetworking.registerGlobalReceiver(OpenBotInventoryPayload.TYPE, (payload, ctx) -> BotInventoryClient.expect(payload, ctx.client()));
	}
}
