package com.dwinovo.numen.api.publicbot;

import com.dwinovo.numen.api.agent.provider.LlmToolCall;
import com.dwinovo.numen.api.agent.loop.AgentLoop;
import com.dwinovo.numen.api.agent.loop.Hold;
import com.dwinovo.numen.api.agent.loop.Phase;
import com.dwinovo.numen.api.brain.CompanionLoop;
import com.dwinovo.numen.api.brain.CompanionLoops;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.server.MinecraftServer;

/**
 * /zbot status 的内容：AI 每次写 Lua 脚本时在第一行注释里写一句“状态”（20 字以内），这里截下来；
 * 再结合大脑当前阶段，返回 bot 此刻在做什么。
 */
public final class PublicStatus {
	public static final int MAX_CHARS = 20;
	private static final Pattern LINE = Pattern.compile("^\\s*--\\s*状态\\s*[:：]\\s*(.+?)\\s*$");

	private static volatile String label;

	private PublicStatus() {
	}

	/** 每次 AI 调用 lua 工具时调用（任意线程）。 */
	static void onToolStarted(LlmToolCall call) {
		if (call == null || !"lua".equals(call.name())) {
			return;
		}
		label = extract(code(call.arguments()));
	}

	static void clear() {
		label = null;
	}

	private static String code(String arguments) {
		try {
			JsonElement parsed = JsonParser.parseString(arguments == null ? "" : arguments);
			if (parsed instanceof JsonObject o && o.get("code") instanceof JsonElement code && code.isJsonPrimitive()) {
				return code.getAsString();
			}
		} catch (RuntimeException ignored) {
		}
		return "";
	}

	static String extract(String code) {
		int seen = 0;
		for (String raw : code.split("\n", 8)) {
			if (raw.isBlank()) {
				continue;
			}
			Matcher m = LINE.matcher(raw);
			if (m.matches()) {
				return clip(m.group(1));
			}
			if (++seen >= 3) {
				break;
			}
		}
		return null;
	}

	private static String clip(String s) {
		String t = s.replaceAll("\\s+", " ").strip();
		if (t.codePointCount(0, t.length()) <= MAX_CHARS) {
			return t;
		}
		return t.substring(0, t.offsetByCodePoints(0, MAX_CHARS)) + "…";
	}

	/** 一句话描述她此刻在做什么。 */
	public static net.minecraft.network.chat.Component describe(MinecraftServer server) {
		NumenPlayer bot = PublicBot.body(server);
		if (bot == null) {
			return tr(com.dwinovo.numen.api.data.ModLanguageData.Keys.PUBLIC_STATUS_AWAY);
		}
		if (bot.isDeadOrDying()) {
			return tr(com.dwinovo.numen.api.data.ModLanguageData.Keys.PUBLIC_STATUS_DEAD);
		}
		Optional<CompanionLoop> brain = CompanionLoops.get(bot.getUUID());
		if (brain.isEmpty()) {
			return tr(com.dwinovo.numen.api.data.ModLanguageData.Keys.PUBLIC_STATUS_NO_BRAIN);
		}
		AgentLoop agent = brain.get().loop();
		Hold hold = agent.hold();
		if (hold == Hold.BLOCKED) {
			return tr(com.dwinovo.numen.api.data.ModLanguageData.Keys.PUBLIC_STATUS_BLOCKED);
		}
		if (hold == Hold.FAILED) {
			return tr(com.dwinovo.numen.api.data.ModLanguageData.Keys.PUBLIC_STATUS_FAILED);
		}
		String doing = label;
		Phase phase = agent.phase();
		if (phase == Phase.TOOLS) {
			return doing != null ? net.minecraft.network.chat.Component.literal(doing) : tr(com.dwinovo.numen.api.data.ModLanguageData.Keys.PUBLIC_STATUS_SCRIPT);
		}
		if (phase == Phase.MODEL) {
			return doing != null
					? net.minecraft.network.chat.Component.translatable(com.dwinovo.numen.api.data.ModLanguageData.Keys.PUBLIC_STATUS_THINKING_AFTER, doing)
					: tr(com.dwinovo.numen.api.data.ModLanguageData.Keys.PUBLIC_STATUS_THINKING);
		}
		if (phase == Phase.COMPACT) {
			return tr(com.dwinovo.numen.api.data.ModLanguageData.Keys.PUBLIC_STATUS_COMPACT);
		}
		if (agent.activity() != null) {
			return doing != null ? net.minecraft.network.chat.Component.literal(doing) : tr(com.dwinovo.numen.api.data.ModLanguageData.Keys.PUBLIC_STATUS_TASK);
		}
		return tr(com.dwinovo.numen.api.data.ModLanguageData.Keys.PUBLIC_STATUS_IDLE);
	}

	private static net.minecraft.network.chat.Component tr(String key) {
		return net.minecraft.network.chat.Component.translatable(key);
	}
}
