package com.dwinovo.numen.api.mixin.inject;

import com.dwinovo.numen.api.platform.ClientProofTask;
import net.minecraft.server.network.ConfigurationTask;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Queue;

/**
 * 配置阶段的任务表在原版品牌、可选步骤之后、{@code JoinWorldTask} 之前排上"问客户端有没有装 Numen"({@link ClientProofTask})。
 *
 * <p>为什么不用 Forge 的 {@code GatherLoginConfigurationTasksEvent}:那个事件在 {@code startConfiguration} 一开头就收任务,
 * 排在原版的品牌那一步之前;原版协议的客户端要收到品牌才登记自己的频道,那时问它还早。
 * 这里在 {@code addOptionalTasks} 末尾追加,不改别的任务,别的模组在同一处追加也互不挡路。
 */
@Mixin(ServerConfigurationPacketListenerImpl.class)
public abstract class ConfigurationProofMixin {

    @Shadow
    @Final
    private Queue<ConfigurationTask> configurationTasks;

    @Inject(method = "addOptionalTasks", at = @At("TAIL"))
    private void numen$askForTheClient(CallbackInfo ci) {
        if (ClientProofTask.required()) {
            configurationTasks.add(new ClientProofTask(((ServerCommonPacketListenerImpl) (Object) this).getConnection()));
        }
    }
}
