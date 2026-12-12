package com.dwinovo.numen.api.mixin.inject;

import com.dwinovo.numen.api.platform.ClientProofTask;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.common.ServerboundPongPacket;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 客户端对配置阶段那一个 ping 的回答({@link ClientProofTask}):原版对 pong 什么也不做,没有别的挂点。 */
@Mixin(ServerCommonPacketListenerImpl.class)
public abstract class ConfigurationPongMixin {

    @Shadow
    @Final
    protected Connection connection;

    @Inject(method = "handlePong", at = @At("HEAD"))
    private void numen$answeredTheProofPing(ServerboundPongPacket pong, CallbackInfo ci) {
        ClientProofTask.answered((ServerCommonPacketListenerImpl) (Object) this, connection, pong);
    }
}
