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
 * /zbot stop：打断公共 AI 当前在做的事，但不让它“停住”。
 * <ol>
 *   <li>走 numen 自带的主人叫停：中断正在跑的 Lua 脚本、停掉身体任务、放弃排队的工具调用、取消进行中的模型请求；</li>
 *   <li>清掉还没处理的消息，免得它马上又按旧消息重来一遍；</li>
 *   <li>立刻解除叫停，回到空闲：下一句公屏消息照常唤醒它。</li>
 * </ol>
 */
public final class PublicControl {
	/** numen 内置的“随下一次调用带上、但不唤醒”的事件类型，用来告诉 AI 刚才为什么被打断。 */
	private static final String NOTE_TYPE = "server_message";

	private PublicControl() {
	}

	private static AgentLoop agent(CompanionLoop loop) {
		return ((CompanionLoopAccessor) (Object) loop).numenPublic$loop();
	}

	/**
	 * @return 是否找到了 bot 并执行
	 */
	public static boolean stop(MinecraftServer server, String who, String reason) {
		NumenPlayer bot = PublicBot.body(server);
		Optional<CompanionLoop> brain = bot == null ? Optional.empty() : CompanionLoops.get(bot.getUUID());
		if (bot == null || brain.isEmpty()) {
			return false;
		}
		AgentLoop agent = agent(brain.get());
		AgentLoopInvoker inv = (AgentLoopInvoker) (Object) agent;

		brain.get().abort();
		int dropped = inv.numenPublic$inbox().takeEntries(System.currentTimeMillis(), server.overworld().getOverworldClockTime()).size();
		if (agent.hold() == Hold.OWNER_STOP) {
			inv.numenPublic$release(Hold.Release.OWNER_SPOKE);
		}
		PublicStatus.clear();

		String why = reason == null || reason.isBlank() ? "" : "（" + reason.strip() + "）";
		Map<String, String> attrs = new LinkedHashMap<>();
		attrs.put("by", who);
		try {
			NumenEvents.emit(bot, NOTE_TYPE, attrs,
				who + " 用 /zbot stop 打断了你" + why + "：刚才的 Lua 脚本、身体任务和还没处理的消息都已清掉。"
					+ "不要原样重跑刚才的脚本，也不要自己接着做被打断的事，除非有人明确让你继续；"
					+ "先想想刚才的做法哪里不对（例如死循环、反复做同一件事、动作太重让服务器卡顿），按玩家新的指示来。",
				false);
		} catch (RuntimeException e) {
			NumenPublic.LOG.warn("[numen-public] 记录打断说明失败", e);
		}
		inv.numenPublic$announceHold();
		agent.pump();

		String name = bot.getName().getString();
		NumenPublic.LOG.info("[numen-public] {} 打断了 {}{}，丢弃 {} 条待处理消息", who, name, why, dropped);
		Component line = Component.literal("[zbot] " + who + " 打断了 " + name + why + "，它已停下手头的事。直接在公屏叫它就能派新活。")
			.withStyle(ChatFormatting.YELLOW);
		for (ServerPlayer p : server.getPlayerList().getPlayers()) {
			if (!(p instanceof NumenPlayer)) {
				p.sendSystemMessage(line);
			}
		}
		return true;
	}
}
