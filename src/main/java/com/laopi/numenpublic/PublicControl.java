package com.laopi.numenpublic;

import com.dwinovo.numen.api.agent.loop.AgentLoop;
import com.dwinovo.numen.api.agent.loop.Hold;
import com.dwinovo.numen.api.brain.CompanionLoop;
import com.dwinovo.numen.api.brain.CompanionLoops;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.event.NumenEvents;
import com.laopi.numenpublic.mixin.AgentLoopInvoker;
import com.laopi.numenpublic.mixin.CompanionLoopAccessor;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * 手动叫停 / 恢复公共 AI。
 * 叫停走 numen 自带的“主人叫停”：立即中断正在跑的 Lua 脚本、停掉身体任务（走路、挖矿等）、放弃排队的工具调用，
 * 然后停在 OWNER_STOP 状态，不再自己开新一轮思考。
 */
public final class PublicControl {
	/** 叫停说明事件：恢复后的第一轮会带给 AI，让它知道为什么被停。 */
	public static final String EVENT = "public_control";

	private PublicControl() {
	}

	private static Optional<CompanionLoop> brain(MinecraftServer server) {
		NumenPlayer bot = PublicBot.body(server);
		return bot == null ? Optional.empty() : CompanionLoops.get(bot.getUUID());
	}

	private static AgentLoop agent(CompanionLoop loop) {
		return ((CompanionLoopAccessor) (Object) loop).numenPublic$loop();
	}

	/** 是否处于“被手动叫停”状态。 */
	public static boolean stopped(MinecraftServer server) {
		return brain(server).map(loop -> agent(loop).hold() == Hold.OWNER_STOP).orElse(false);
	}

	/**
	 * 叫停公共 AI。
	 * @return 是否找到了 bot 并执行
	 */
	public static boolean stop(MinecraftServer server, String who, String reason) {
		NumenPlayer bot = PublicBot.body(server);
		Optional<CompanionLoop> loop = brain(server);
		if (bot == null || loop.isEmpty()) {
			return false;
		}
		loop.get().abort();
		String why = reason == null || reason.isBlank() ? "" : "（" + reason.strip() + "）";

		Map<String, String> attrs = new LinkedHashMap<>();
		attrs.put("by", who);
		try {
			NumenEvents.emit(bot, EVENT, attrs,
				who + " 手动叫停了你" + why + "。你刚才正在跑的 Lua 脚本和身体任务都已被停止。"
					+ "下次有人叫你时，先想想刚才的做法哪里不对（例如脚本死循环、反复做同一件事、动作太重让服务器卡顿），"
					+ "换个更稳妥的做法；不要原样重跑刚才的脚本，也不要自己接着做被叫停的事，除非有人明确让你继续。",
				false);
		} catch (RuntimeException e) {
			NumenPublic.LOG.warn("[numen-public] 记录叫停说明失败", e);
		}

		String name = bot.getName().getString();
		NumenPublic.LOG.info("[numen-public] {} 叫停了 {}{}", who, name, why);
		Component line = Component.literal("[numen-public] " + who + " 叫停了 " + name + why
			+ "。在公屏叫它的名字，或 OP 执行 /numenpublic resume，它会继续接活。").withStyle(ChatFormatting.YELLOW);
		for (ServerPlayer p : server.getPlayerList().getPlayers()) {
			if (!(p instanceof NumenPlayer)) {
				p.sendSystemMessage(line);
			}
		}
		return true;
	}

	/**
	 * 解除叫停。只解除“被手动叫停”，不影响死亡、模型不可用等其他暂停。
	 * @return 原来是否处于叫停状态
	 */
	public static boolean resume(MinecraftServer server, String who) {
		Optional<CompanionLoop> loop = brain(server);
		if (loop.isEmpty()) {
			return false;
		}
		AgentLoop agent = agent(loop.get());
		if (agent.hold() != Hold.OWNER_STOP) {
			return false;
		}
		AgentLoopInvoker inv = (AgentLoopInvoker) (Object) agent;
		inv.numenPublic$release(Hold.Release.OWNER_SPOKE);
		inv.numenPublic$announceHold();
		agent.pump();
		NumenPublic.LOG.info("[numen-public] {} 让公共 AI 恢复接活", who);
		return true;
	}
}
