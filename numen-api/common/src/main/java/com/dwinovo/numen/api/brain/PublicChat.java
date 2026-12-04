package com.dwinovo.numen.api.brain;

import com.dwinovo.numen.api.agent.loop.LoopEvent;
import com.dwinovo.numen.api.entity.CompanionRegistry;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.platform.ServerLifecycle;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 主人逐只选择的公屏镜像,只发新消息;不让假玩家把播报再收进模型。 */
public final class PublicChat {
    private static final class Visibility {
        long run = -1;
        boolean publishing;
        Boolean pending;
    }
    private static final Map<UUID, Visibility> VISIBILITY = new HashMap<>();
    static { ServerLifecycle.onStopped(VISIBILITY::clear); }
    private PublicChat() {}

    public static boolean enabled(MinecraftServer server, UUID companion) {
        CompanionRegistry.Entry entry = CompanionRegistry.get(server).find(companion);
        return entry != null && entry.publicChat() && !entry.removed();
    }

    static void ownerInput(MinecraftServer server, UUID owner, List<UUID> companions, String text) {
        ServerPlayer player = server.getPlayerList().getPlayer(owner);
        if (player == null || text == null || text.isBlank()) return;
        for (UUID companion : companions) {
            recordInput(companion, enabled(server, companion));
            input(server, companion, player, text);
        }
    }

    static void sharedInput(MinecraftServer server, UUID companion, ServerPlayer player, String text, boolean publicAtSend) {
        recordInput(companion, publicAtSend && enabled(server, companion));
        if (publicAtSend) input(server, companion, player, text);
    }

    private static void recordInput(UUID companion, boolean publicAtSend) {
        Visibility visibility = VISIBILITY.computeIfAbsent(companion, id -> new Visibility());
        visibility.pending = visibility.pending == null ? publicAtSend : visibility.pending && publicAtSend;
        if (!publicAtSend) visibility.publishing = false;
    }

    static void sharedQuestion(MinecraftServer server, UUID companion, ServerPlayer player, String text) {
        input(server, companion, player, text);
    }

    static void sharedAnswer(MinecraftServer server, UUID companion, UUID guest, String text, boolean publicAtSend) {
        if (!publicAtSend || !enabled(server, companion)) return;
        String name = CompanionRegistry.get(server).find(companion).name();
        // 请求者已经从 SharedReply 收到朗读与聊天行,不重复播一条公屏镜像。
        for (ServerPlayer viewer : server.getPlayerList().getPlayers())
            if (!(viewer instanceof NumenPlayer) && !viewer.getUUID().equals(guest))
                viewer.sendSystemMessage(Component.literal("[Numen] <" + name + "> " + text));
    }

    static void hideCurrent(UUID companion) {
        Visibility visibility = VISIBILITY.get(companion);
        if (visibility != null) visibility.publishing = false;
    }

    private static void input(MinecraftServer server, UUID companion, ServerPlayer player, String text) {
        if (!enabled(server, companion)) return;
        String name = CompanionRegistry.get(server).find(companion).name();
        broadcast(server, "[Numen] <" + player.getGameProfile().getName() + " → " + name + "> " + text);
    }

    /** 开轮时锁定可见性,后来打开开关不会把已经开始的私人回复公开。 */
    static void attach(MinecraftServer server, CompanionLoop loop) {
        Visibility visibility = VISIBILITY.computeIfAbsent(loop.companion(), id -> new Visibility());
        loop.subscribe(event -> {
            if (event instanceof LoopEvent.RunStarted started) {
                visibility.run = started.runId();
                visibility.publishing = enabled(server, loop.companion()) && Boolean.TRUE.equals(visibility.pending);
                visibility.pending = null;
            } else if (event instanceof LoopEvent.TurnStarted started && started.ownerSpoke() && visibility.pending != null) {
                visibility.publishing &= visibility.pending;
                visibility.pending = null;
            } else if (event instanceof LoopEvent.AssistantMessage message
                    && message.runId() == visibility.run && visibility.publishing && enabled(server, loop.companion())) {
                String text = message.turn().content();
                if (text == null || text.isBlank()) return;
                String name = CompanionRegistry.get(server).find(loop.companion()).name();
                broadcast(server, "[Numen] <" + name + "> " + text);
            } else if (event instanceof LoopEvent.Halted halted) {
                visibility.run = -1;
                visibility.publishing = false;
                if (halted.reason() != com.dwinovo.numen.api.agent.loop.HaltReason.OWNER_STEER) {
                    visibility.pending = null;
                }
            }
        });
    }

    private static void broadcast(MinecraftServer server, String text) {
        Component line = Component.literal(text);
        for (ServerPlayer viewer : server.getPlayerList().getPlayers()) {
            if (!(viewer instanceof NumenPlayer)) viewer.sendSystemMessage(line);
        }
    }
}
