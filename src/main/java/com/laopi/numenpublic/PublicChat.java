package com.laopi.numenpublic;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.event.NumenEvents;
import com.dwinovo.numen.api.sdk.EntityLabel;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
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

	/** numen 面板（N/Y）里对公共 AI 打的字：按点名处理，并在公屏回显，让其他人知道它在回答谁。 */
	public static void fromPanel(ServerPlayer sender, String raw) {
		String text = raw == null ? "" : raw.strip();
		if (text.isEmpty()) {
			return;
		}
		long now = System.currentTimeMillis();
		Long last = LAST.get(sender.getUUID());
		if (last != null && now - last < PublicConfig.get().chatCooldownMs) {
			sender.sendSystemMessage(Component.literal("[numen-public] 说得太快了，稍等一下再发"));
			return;
		}
		LAST.put(sender.getUUID(), now);
		MinecraftServer server = sender.level().getServer();
		String name = sender.getGameProfile().name();
		if (!deliver(server, sender, name, text, true)) {
			sender.sendSystemMessage(Component.literal("[numen-public] 公共 AI 现在不在世界里"));
			return;
		}
		NumenPlayer bot = PublicBot.body(server);
		String botName = bot != null ? bot.getName().getString() : PublicConfig.get().botName;
		int max = PublicConfig.get().maxMessageChars;
		String shown = text.length() > max ? text.substring(0, max) + "…" : text;
		Component echo = Component.literal("[面板] <" + name + "> @" + botName + " " + shown).withStyle(ChatFormatting.GRAY);
		for (ServerPlayer p : server.getPlayerList().getPlayers()) {
			// 发送者的 numen 客户端已经在本地显示了这句话，不再重复
			if (!(p instanceof NumenPlayer) && p != sender) {
				p.sendSystemMessage(echo);
			}
		}
		server.sendSystemMessage(echo);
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

		// 被叫停后只有 /numenpublic resume 能恢复；消息照常排队，恢复后一并处理。点名的人给个提示，免得以为它坏了
		if (mentioned && sender != null && PublicControl.stopped(server)) {
			sender.sendSystemMessage(Component.literal("[numen-public] " + bot.getName().getString()
				+ " 已被叫停，你的话已记下，OP 执行 /numenpublic resume 后它会处理").withStyle(ChatFormatting.GRAY));
		}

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
