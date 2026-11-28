package com.laopi.numenpublic.mixin;

import com.dwinovo.numen.api.agent.inbox.EventQueue;
import com.dwinovo.numen.api.agent.loop.AgentLoop;
import com.dwinovo.numen.api.agent.loop.Hold;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * /zbot stop 用：numen 的“主人叫停”会停在 OWNER_STOP，只能由主人开口解除；
 * 公共 AI 的主人是虚拟账号，所以叫停后这里直接解除，并清掉排队消息，让它回到空闲、等下一句话。
 */
@Mixin(value = AgentLoop.class, remap = false)
public interface AgentLoopInvoker {
	@Invoker("release")
	void numenPublic$release(Hold.Release release);

	@Invoker("announceHold")
	void numenPublic$announceHold();

	@Accessor("inbox")
	EventQueue numenPublic$inbox();
}
