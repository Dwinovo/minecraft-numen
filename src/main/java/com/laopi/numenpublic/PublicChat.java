package com.laopi.numenpublic;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.event.NumenEvents;
import com.dwinovo.numen.api.sdk.EntityLabel;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.network.chat.PlayerChatMessage;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/** 公屏聊天 → 公共 AI 的 public_chat 事件。 */
public final class PublicChat {
	public static final String EVENT = "public_chat";

	private static final Map<UUID, Long> LAST = new ConcurrentHashMap<>();

	private PublicChat() {
	}

	public static void onChat(PlayerChatMessage message, ServerPlayer sender) {
		if (sender == null || sender instanceof NumenPlayer) {
			return;
		}
		long now = System.currentTimeMillis();
		Long last = LAST.get(sender.getUUID());
		if (last != null && now - last < PublicConfig.get().chatCooldownMs) {
			return;
		}
		LAST.put(sender.getUUID(), now);
		deliver(sender.level().getServer(), sender, sender.getGameProfile().name(), message.signedContent(), false);
	}

	/**
	 * 把一句话作为 public_chat 交给公共 AI。
	 * @param sender 说话的玩家，控制台为 null
	 * @param forceMention 强制按“点名”处理（/numenpublic ask 用）
	 * @return 是否送达
	 */
	public static boolean deliver(MinecraftServer server, ServerPlayer sender, String fromName, String raw, boolean forceMention) {
		NumenPlayer bot = PublicBot.body(server);
		if (bot == null || bot.isRemoved() || bot.isDeadOrDying() || raw == null) {
			return false;
		}
		String text = raw.strip();
		if (text.isEmpty()) {
			return false;
		}
		PublicConfig cfg = PublicConfig.get();
		if (text.length() > cfg.maxMessageChars) {
			text = text.substring(0, cfg.maxMessageChars) + "…";
		}

		boolean mentioned = forceMention || mentions(text, bot.getName().getString());

		Map<String, String> attrs = new LinkedHashMap<>();
		attrs.put("from", fromName);
		if (sender != null) {
			attrs.put("id", "player@" + EntityLabel.code(sender.getUUID()));
			attrs.put("dimension", sender.level().dimension().identifier().toString());
			attrs.put("pos", sender.getBlockX() + "," + sender.getBlockY() + "," + sender.getBlockZ());
			if (sender.level() == bot.level()) {
				attrs.put("distance", String.valueOf(Math.round(sender.distanceTo(bot))));
			}
		}
		attrs.put("mentioned", String.valueOf(mentioned));

		try {
			// 点名的消息打断正在跑的脚本（身体上的任务继续），闲聊只排队等下一轮
			NumenEvents.emit(bot, EVENT, attrs, text, mentioned);
			return true;
		} catch (RuntimeException e) {
			NumenPublic.LOG.warn("[numen-public] 转交公屏消息失败", e);
			return false;
		}
	}

	static boolean mentions(String text, String botName) {
		String t = text.toLowerCase(Locale.ROOT);
		String n = botName.toLowerCase(Locale.ROOT);
		int i = t.indexOf(n);
		while (i >= 0) {
			boolean leftOk = i == 0 || !Character.isLetterOrDigit(t.charAt(i - 1)) || t.charAt(i - 1) == '@';
			int end = i + n.length();
			boolean rightOk = end >= t.length() || !Character.isLetterOrDigit(t.charAt(end));
			if (leftOk && rightOk) {
				return true;
			}
			i = t.indexOf(n, i + 1);
		}
		return false;
	}

	public static void forget(UUID player) {
		LAST.remove(player);
	}
}
