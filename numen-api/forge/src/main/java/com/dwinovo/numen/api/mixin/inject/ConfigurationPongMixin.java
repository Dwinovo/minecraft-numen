package com.dwinovo.numen.api.mixin.inject;

import com.dwinovo.numen.api.platform.ClientProofTask;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketUtils;
import net.minecraft.network.protocol.common.ServerboundPongPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 客户端对配置阶段那一个 ping 的回答({@link ClientProofTask}):原版对 pong 什么也不做,没有别的挂点。
 * 放行与断开会接着动配置任务队列,照原版配置阶段其他包的惯用法先切到服务端主线程:不在主线程时
 * {@code ensureRunningOnSameThread} 把这个包排到主线程再处理一遍,并抛出的异常由连接层接住。
 */
@Mixin(ServerCommonPacketListenerImpl.class)
public abstract class ConfigurationPongMixin {

    @Shadow
    @Final
    protected Connection connection;

    @Shadow
    @Final
    protected MinecraftServer server;

    @Inject(method = "handlePong", at = @At("HEAD"))
    private void numen$answeredTheProofPing(ServerboundPongPacket pong, CallbackInfo ci) {
        PacketUtils.ensureRunningOnSameThread(pong, (ServerCommonPacketListenerImpl) (Object) this, server);
        ClientProofTask.answered((ServerCommonPacketListenerImpl) (Object) this, connection, pong);
    }
}
