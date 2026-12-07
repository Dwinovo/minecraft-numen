package com.dwinovo.numen.api.publicbot;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * 服务端 → 装了 numen-public 客户端的玩家：紧接着要打开的 6 行箱子界面是公共 AI 的背包，请换成自绘界面。
 * 只有客户端注册了这个通道时服务端才会发送，原版客户端不受影响。entityId &lt; 0 表示取消。
 */
public record OpenBotInventoryPayload(int entityId, String title) implements CustomPacketPayload {
	public static final Type<OpenBotInventoryPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath("numen", "open_bot_inventory"));
	public static final StreamCodec<RegistryFriendlyByteBuf, OpenBotInventoryPayload> CODEC = StreamCodec.composite(
		ByteBufCodecs.VAR_INT, OpenBotInventoryPayload::entityId,
		ByteBufCodecs.stringUtf8(256), OpenBotInventoryPayload::title,
		OpenBotInventoryPayload::new
	);
	public static final OpenBotInventoryPayload CANCEL = new OpenBotInventoryPayload(-1, "");

	/** 客户端收到:记下"下一个箱子界面是她的背包"。 */
	public static void handle(OpenBotInventoryPayload p) {
		com.dwinovo.numen.api.network.ClientPayloadSink.botInventory.accept(p);
	}

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
