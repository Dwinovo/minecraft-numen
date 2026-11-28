package com.laopi.numenpublic;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;

/** 服务端和客户端都会执行：只注册双方共用的网络包。公共 AI 的服务端逻辑在 {@link NumenPublic}。 */
public final class NumenPublicCommon implements ModInitializer {
	public static final String MOD_ID = "numen_public";

	@Override
	public void onInitialize() {
		PayloadTypeRegistry.clientboundPlay().register(OpenBotInventoryPayload.TYPE, OpenBotInventoryPayload.CODEC);
	}
}
