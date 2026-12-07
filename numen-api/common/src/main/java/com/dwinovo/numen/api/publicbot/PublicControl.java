package com.dwinovo.numen.api.publicbot;

import com.dwinovo.numen.api.agent.loop.LoopEvent;
import com.dwinovo.numen.api.brain.CompanionLoop;
import com.dwinovo.numen.api.brain.CompanionLoops;
import com.dwinovo.numen.api.entity.Companions;
import com.dwinovo.numen.api.entity.NumenPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Consumer;

/**
 * 公共 AI 的一生:建、恢复、配置、说话、停下。
 *
 * <p>她的身体和私人同伴是同一套东西——召唤走 {@link Companions#summon},大脑走 {@link CompanionLoops}——区别只在她挂在
 * 虚拟主人名下,所以"谁在听她说话"要接到公屏上({@link #broadcast})。
 *
 * <p>线程:服务端主线程。
 */
public final class PublicControl {

    /** 已经订阅过回合事件的循环。 */
    private static final Set<CompanionLoop> SUBSCRIBED = Collections.newSetFromMap(new WeakHashMap<>());

    private PublicControl() {
    }

    /** 服务器起来后调用:把公共 AI 放回世界。 */
    public static void restore(MinecraftServer server) {
        Map.Entry<java.util.UUID, com.dwinovo.numen.api.entity.CompanionRegistry.Entry> e = PublicBot.entry(server);
        if (e == null) {
            return;
        }
        if (e.getValue().removed()) {
            com.dwinovo.numen.api.Constants.LOG.warn("[numen-public] 公共 AI {} 处于移除状态:{}",
                    e.getValue().name(), e.getValue().removedFor());
            return;
        }
        Companions.respawnAllOwnedBy(server, PublicOwner.UUID);
    }

    /** 在 {@code at} 处建一位公共 AI;已经有一位就直接召回她。 */
    public static void setup(MinecraftServer server, ServerLevel level, Vec3 at, Consumer<Component> reply) {
        Map.Entry<java.util.UUID, com.dwinovo.numen.api.entity.CompanionRegistry.Entry> existing = PublicBot.entry(server);
        String name = existing != null ? existing.getValue().name() : "bot";
        Companions.summon(server, PublicOwner.UUID, name, level, at, arrival -> {
            NumenPlayer body = arrival.body();
            if (body == null) {
                reply.accept(Component.translatable(
                        com.dwinovo.numen.api.data.ModLanguageData.Keys.NOTICE_PUBLIC_SETUP_FAILED,
                        arrival.refusal() == null ? "" : arrival.refusal().getString()));
                return;
            }
            configure(body);
            PublicPanel.refreshAll(server);
            reply.accept(Component.translatable(
                    com.dwinovo.numen.api.data.ModLanguageData.Keys.NOTICE_PUBLIC_SETUP_DONE, body.getName().getString()));
        });
    }

    /** 每具她的新身体都走一次,幂等。 */
    public static void configure(NumenPlayer body) {
        if (!PublicBot.is(body)) {
            return;
        }
        CompanionLoops.get(body.getUUID()).ifPresent(loop -> {
            if (!SUBSCRIBED.add(loop)) {
                return;
            }
            loop.subscribe(event -> {
                if (event instanceof LoopEvent.ToolStarted started) {
                    PublicStatus.onToolStarted(started.call());
                    return;
                }
                if (event instanceof LoopEvent.AssistantMessage message) {
                    String said = message.turn().content() == null ? "" : message.turn().content().strip();
                    if (!said.isEmpty()) {
                        body.level().getServer().execute(() -> broadcast(body.level().getServer(), said));
                    }
                }
            });
        });
    }

    /** 她的话进公屏:发给所有真人玩家,装了小助手的玩家已经在面板里看到,不重复。 */
    public static void broadcast(MinecraftServer server, String said) {
        NumenPlayer body = PublicBot.body(server);
        String name = body != null ? body.getName().getString() : "bot";
        Component line = Component.translatable(
                com.dwinovo.numen.api.data.ModLanguageData.Keys.PUBLIC_SAID, name, said);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (!(p instanceof NumenPlayer) && !PublicPanel.canView(p)) {
                p.sendSystemMessage(line);
            }
        }
        server.sendSystemMessage(line);
    }

    /** 让她停下:管理员用。 */
    public static boolean stop(MinecraftServer server) {
        NumenPlayer body = PublicBot.body(server);
        if (body == null) {
            return false;
        }
        CompanionLoops.get(body.getUUID()).ifPresent(CompanionLoop::abort);
        return true;
    }
}
