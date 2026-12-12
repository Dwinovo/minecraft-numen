package com.dwinovo.numen.api;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.Minecraft;


public class NumenFabricClient implements ClientModInitializer {

    @Override
    public void onInitializeClient() {
        // 下行 payload 的处理体住在客户端源码集,先挂进主源码集的挂点
        com.dwinovo.numen.api.client.ClientPayloadHandlers.install();
        // 这台电脑自己的文件住在 config/numen/client/;旧版散放在 config/numen/ 根下的先接过来。
        // 根从 loader 拿,不问 Minecraft
        // (datagen 里模组照样构造,那时没有 Minecraft 实例)。
        com.dwinovo.numen.api.client.ClientFiles.migrate(com.dwinovo.numen.api.NumenPaths.config(),
                com.dwinovo.numen.api.home.Homes.clientDir());

        // 把只在客户端存在的能力接给插件那扇门。接上了本身就是"这是客户端"的判据——
        // 专用服务器上没人接,插件的 onClient 自然成空操作,不必让每个插件自己去问一遍加载器"我在哪一侧"。
        com.dwinovo.numen.api.NumenPlugins.bindClient(com.dwinovo.numen.api.NumenGateway::emit);

        // 读回上次选择的 GUI 主题(config/numen/client/ui.json)。
        com.dwinovo.numen.api.client.screen.UiTheme.init(com.dwinovo.numen.api.home.Homes.clientDir());

        // N → companion roster panel (chat entry + settings/reset live in there).
        KeyMappingHelper.registerKeyMapping(com.dwinovo.numen.api.client.NumenKeys.OPEN_ROSTER);
        // R(hold) → companion wheel; Y → quick chat; V(hold) → quick voice.
        KeyMappingHelper.registerKeyMapping(com.dwinovo.numen.api.client.NumenKeys.COMPANION_WHEEL);
        KeyMappingHelper.registerKeyMapping(com.dwinovo.numen.api.client.NumenKeys.TALK_COMPANION);
        KeyMappingHelper.registerKeyMapping(com.dwinovo.numen.api.client.NumenKeys.QUICK_VOICE);

        // HUD:画哪几样、谁压着谁在 NumenHud 里排。HUD 是 HudElementRegistry 的图层:这一层带整个 NumenHud。
        net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry.addLast(
                net.minecraft.resources.Identifier.fromNamespaceAndPath(Constants.MOD_ID, "hud"),
                (g, delta) -> com.dwinovo.numen.api.client.hud.NumenHud.render(g));
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK
                .register(client -> {
                    com.dwinovo.numen.api.client.NumenKeys.tick();
                    com.dwinovo.numen.api.client.agent.ClientCompanions.tick();
                });

        net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents.DISCONNECT
                .register((handler, client) -> {
                    // 服务端推来的一切都不算了:别让上一个存档的东西漂进下一个存档
                    com.dwinovo.numen.api.client.agent.ClientCompanions.disconnected();
                    com.dwinovo.numen.api.network.NumenNetwork.disconnectedFromServer();
                    com.dwinovo.numen.api.client.data.ClientNumenState.clear();
                    com.dwinovo.numen.api.client.agent.KnownSkins.clear();
                    com.dwinovo.numen.api.client.hud.SpeechBubbles.clear();
                    com.dwinovo.numen.api.client.chat.QuickVoice.clear();
                    com.dwinovo.numen.api.client.chat.ChatLines.clearLive();
                    com.dwinovo.numen.api.client.agent.NumenRoster.instance().clear();
                    com.dwinovo.numen.api.client.consent.ConsentCards.clear();
                });

        // 世界空间的覆盖层走原版 gizmo 通道:BEFORE_GIZMOS 在 LevelRenderer.finalizeGizmoCollection() 之前触发,
        // 渲染帧的 gizmo 收集器在位,回调里直接 Gizmos.* 提交、当帧出画。
        // 头顶气泡不在这里——它走生物实体渲染提交的开头(MixinLivingEntityRenderer),
        // 与名牌同管线,光影下才正常。
        net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents.BEFORE_GIZMOS
                .register(context -> com.dwinovo.numen.api.client.consent.ConsentOutlines.emit());
    }
}
