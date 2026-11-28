package com.laopi.numenpublic.mixin;

import com.dwinovo.numen.api.agent.loop.AgentLoop;
import com.dwinovo.numen.api.brain.CompanionLoop;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** 取到伙伴大脑内部的 AgentLoop，用于查询/解除“被叫停”状态。 */
@Mixin(value = CompanionLoop.class, remap = false)
public interface CompanionLoopAccessor {
	@Accessor("loop")
	AgentLoop numenPublic$loop();
}
