package com.laopi.numenpublic.mixin;

import com.dwinovo.numen.api.agent.loop.AgentLoop;
import com.dwinovo.numen.api.agent.loop.Hold;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * numen 的“主人叫停”只能被主人开口解除，公共 AI 的主人是虚拟账号、永远不会开口，
 * 所以这里直接调用内部的 release，让玩家点名或 /numenpublic resume 时能恢复。
 */
@Mixin(value = AgentLoop.class, remap = false)
public interface AgentLoopInvoker {
	@Invoker("release")
	void numenPublic$release(Hold.Release release);

	@Invoker("announceHold")
	void numenPublic$announceHold();
}
