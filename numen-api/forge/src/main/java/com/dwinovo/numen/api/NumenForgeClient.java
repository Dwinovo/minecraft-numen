package com.dwinovo.numen.api;

import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.IEventBus;

/**
 * Client entry point for Forge 1.20.4. Forge keeps separate mod and game event buses: registration events (key mappings /
 * GUI overlays) go on the mod bus, the per-tick / world-render / disconnect hooks go on the game bus
 * ({@link MinecraftForge#EVENT_BUS}).
 *
 * <p>Invoked from {@link NumenMod} only when {@code FMLEnvironment.dist} is the physical client, so none of these
 * client-only types load on a dedicated server.
 */
public final class NumenForgeClient {

    private NumenForgeClient() {}

    /** Wire every client listener. {@code modBus} is the mod event bus from the constructor. */
    public static void init(IEventBus modBus) {
        // 下行 payload 的处理体住在客户端源码集,先挂进主源码集的挂点
        com.dwinovo.numen.api.client.ClientPayloadHandlers.install();
        // 这台电脑自己的文件住在 config/numen/client/;旧版散放在 config/numen/ 根下的先接过来。
        // 根从 FML 拿,不问 Minecraft
        // (datagen 里模组照样构造,那时没有 Minecraft 实例)。
        com.dwinovo.numen.api.client.ClientFiles.migrate(com.dwinovo.numen.api.NumenPaths.config(),
                com.dwinovo.numen.api.home.Homes.clientDir());

        // 把只在客户端存在的能力接给插件那扇门。接上了本身就是"这是客户端"的判据——
        // 专用服务器上没人接,插件的 onClient 自然成空操作,不必让每个插件自己去问一遍加载器"我在哪一侧"。
        com.dwinovo.numen.api.NumenPlugins.bindClient(com.dwinovo.numen.api.NumenGateway::emit);

        // 读回上次选择的 GUI 主题(config/numen/client/ui.json)。
        com.dwinovo.numen.api.client.screen.UiTheme.init(com.dwinovo.numen.api.home.Homes.clientDir());

        // Mod bus — registration events.
        modBus.addListener(NumenForgeClient::registerKeyMappings);
        modBus.addListener(NumenForgeClient::registerGuiOverlays);
        // Game bus — per-tick / world-render / disconnect.
        MinecraftForge.EVENT_BUS.addListener(NumenForgeClient::onClientTick);
        MinecraftForge.EVENT_BUS.addListener(NumenForgeClient::onLoggingOut);
        MinecraftForge.EVENT_BUS.addListener(NumenForgeClient::onRenderLevel);
    }

    static void onRenderLevel(RenderLevelStageEvent event) {
        // 世界空间的覆盖层(半透明方块阶段之后)。
        // 头顶气泡不在这里——它走玩家实体渲染尾部(MixinPlayerRenderer),
        // 与名牌同管线,光影下才正常。
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
            com.dwinovo.numen.api.client.consent.ConsentOutlines.render(event.getPoseStack(), event.getCamera());
        }
    }

    static void registerKeyMappings(RegisterKeyMappingsEvent event) {
        // G → companion roster panel (chat entry + settings/reset live in there).
        event.register(com.dwinovo.numen.api.client.NumenKeys.OPEN_ROSTER);
        // R(hold) → companion wheel; Y → quick chat; V(hold) → quick voice.
        event.register(com.dwinovo.numen.api.client.NumenKeys.COMPANION_WHEEL);
        event.register(com.dwinovo.numen.api.client.NumenKeys.TALK_COMPANION);
        event.register(com.dwinovo.numen.api.client.NumenKeys.QUICK_VOICE);
    }

    static void registerGuiOverlays(RegisterGuiOverlaysEvent event) {
        // HUD:画哪几样、谁压着谁在 NumenHud 里排
        event.registerAboveAll("hud",
                (gui, g, partialTick, screenWidth, screenHeight) -> com.dwinovo.numen.api.client.hud.NumenHud.render(g));
    }

    static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        com.dwinovo.numen.api.client.NumenKeys.tick();
        com.dwinovo.numen.api.client.agent.ClientCompanions.tick();
    }

    static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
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
    }
}
