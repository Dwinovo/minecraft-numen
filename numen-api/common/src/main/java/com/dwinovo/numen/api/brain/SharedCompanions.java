package com.dwinovo.numen.api.brain;

import com.dwinovo.numen.api.agent.loop.LoopEvent;
import com.dwinovo.numen.api.data.ModLanguageData.Keys;
import com.dwinovo.numen.api.entity.CompanionRegistry;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.network.NumenNetwork;
import com.dwinovo.numen.api.network.payload.SharedReplyPayload;
import com.dwinovo.numen.api.network.payload.SharedRosterPayload;
import com.dwinovo.numen.api.network.payload.SharedSayPayload;
import com.dwinovo.numen.api.platform.ServerLifecycle;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 主人明确开放的共享交流。只借用原有大脑与绑定,不把主人的管理权限、历史或 Feed 发给来客。服务端主线程。 */
public final class SharedCompanions {
    private record Request(UUID guest, String text, boolean publicChat) {}
    private static final class Exchange {
        final UUID guest;
        final String tag;
        long run = -1;
        Exchange(UUID guest, UUID companion) {
            this.guest = guest;
            this.tag = "shared:" + companion + ":" + guest;
        }
    }
    private static final Map<UUID, ArrayDeque<Request>> PENDING = new HashMap<>();
    private static final Map<UUID, Exchange> ACTIVE = new HashMap<>();
    private static final Map<UUID, List<SharedRosterPayload.Entry>> SENT = new HashMap<>();

    static {
        ServerLifecycle.onStopped(() -> { PENDING.clear(); ACTIVE.clear(); SENT.clear(); });
    }
    private SharedCompanions() {}

    public static void reconnect(UUID player) { SENT.remove(player); }

    /** 唯一的开关入口:身份来自连接,只允许注册表中的主人更改。 */
    public static boolean setShared(ServerPlayer from, UUID companion, boolean shared) {
        CompanionRegistry registry = CompanionRegistry.get(from.server);
        CompanionRegistry.Entry entry = registry.find(companion);
        if (entry == null || !entry.owner().equals(from.getUUID())) return false;
        registry.put(companion, entry.withSharing(shared));
        if (!shared) cancel(from.server, companion);
        syncAll(from.server);
        return true;
    }

    /** 公开聊天由主人单独选择,不改变共享交流或模型绑定。 */
    public static boolean setPublicChat(ServerPlayer from, UUID companion, boolean enabled) {
        CompanionRegistry registry = CompanionRegistry.get(from.server);
        CompanionRegistry.Entry entry = registry.find(companion);
        if (entry == null || !entry.owner().equals(from.getUUID())) return false;
        registry.put(companion, entry.withPublicChat(enabled));
        if (!enabled) PublicChat.hideCurrent(companion);
        syncAll(from.server);
        return true;
    }

    /** 主人在场、同伴身体在场且已开放,才接收其他玩家的输入。此处从不改模型绑定。 */
    public static boolean available(MinecraftServer server, UUID guest, UUID companion) {
        CompanionRegistry.Entry entry = CompanionRegistry.get(server).find(companion);
        return entry != null && !entry.owner().equals(guest) && entry.shared() && !entry.removed()
                && server.getPlayerList().getPlayer(entry.owner()) != null
                && NumenPlayer.findByUuid(server, companion) != null;
    }


    public static void say(ServerPlayer from, UUID companion, String text) {
        if (!Presence.hasClient(from.getUUID()) || !available(from.server, from.getUUID(), companion)
                || text == null || text.isBlank() || text.length() > SharedSayPayload.MAX_TEXT) {
            notice(from, Keys.SHARING_DENIED);
            return;
        }
        ArrayDeque<Request> queue = PENDING.computeIfAbsent(companion, id -> new ArrayDeque<>());
        if (queue.size() >= 64 || queue.stream().filter(r -> r.guest().equals(from.getUUID())).count() >= 8) {
            notice(from, Keys.SHARING_BUSY);
            return;
        }
        queue.addLast(new Request(from.getUUID(), text, PublicChat.enabled(from.server, companion)));
    }

    /** 为每次 run 锁定来客,不因主人中途切换会话而把先前的私人回复转发给来客。 */
    public static void attach(MinecraftServer server, CompanionLoop loop) {
        PublicChat.attach(server, loop);
        loop.subscribe(event -> {
            if (event instanceof LoopEvent.Halted) {
                cancel(server, loop.companion());
                return;
            }
            Exchange exchange = ACTIVE.get(loop.companion());
            if (exchange == null) return;
            if (event instanceof LoopEvent.RunStarted started && exchange.run == -1 && exchange.tag.equals(loop.conversation())) {
                exchange.run = started.runId();
            } else if (event instanceof LoopEvent.AssistantMessage message && message.runId() == exchange.run) {
                ServerPlayer guest = server.getPlayerList().getPlayer(exchange.guest);
                String text = message.turn().content();
                if (guest != null && available(server, exchange.guest, loop.companion()) && text != null && !text.isBlank()) {
                    String name = CompanionRegistry.get(server).find(loop.companion()).name();
                    NumenNetwork.sendToPlayer(guest, new SharedReplyPayload(loop.companion(), name, text));
                }
            } else if (event instanceof LoopEvent.TurnFailed
                    || event instanceof LoopEvent.HoldChanged changed && changed.cause() != null) {
                ServerPlayer guest = server.getPlayerList().getPlayer(exchange.guest);
                if (guest != null) notice(guest, Keys.SHARING_FAILED);
                ACTIVE.remove(loop.companion());
            }
        });
    }

    /** 等上一轮彻底收场才交下一位的话,不把来客嫁接到主人的在飞回合上。 */
    public static void tick(MinecraftServer server) {
        syncAll(server);
        for (UUID companion : List.copyOf(ACTIVE.keySet())) {
            Exchange exchange = ACTIVE.get(companion);
            CompanionLoop loop = CompanionLoops.get(companion).orElse(null);
            if (!available(server, exchange.guest, companion) || server.getPlayerList().getPlayer(exchange.guest) == null
                    || loop == null || loop.settled()) {
                ACTIVE.remove(companion);
                if (loop != null && exchange.tag.equals(loop.conversation())) loop.inConversation(null);
            }
        }
        for (UUID companion : List.copyOf(PENDING.keySet())) {
            ArrayDeque<Request> queue = PENDING.get(companion);
            queue.removeIf(r -> {
                ServerPlayer guest = server.getPlayerList().getPlayer(r.guest());
                boolean invalid = guest == null || !available(server, r.guest(), companion);
                if (invalid && guest != null) notice(guest, Keys.SHARING_DENIED);
                return invalid;
            });
            if (queue.isEmpty()) { PENDING.remove(companion); continue; }
            CompanionLoop loop = CompanionLoops.get(companion).orElse(null);
            if (ACTIVE.containsKey(companion) || loop != null && (!loop.settled() || loop.phase() != null)) continue;
            if (loop == null || loop.status().hold() != null) {
                Request rejected = queue.removeFirst();
                ServerPlayer guest = server.getPlayerList().getPlayer(rejected.guest());
                if (guest != null) notice(guest, Keys.SHARING_FAILED);
                continue;
            }
            Request request = queue.removeFirst();
            ServerPlayer guest = server.getPlayerList().getPlayer(request.guest());
            Exchange exchange = new Exchange(request.guest(), companion);
            ACTIVE.put(companion, exchange);
            loop.inConversation(exchange.tag);
            PublicChat.sharedInput(server, companion, guest, request.text(), request.publicChat());
            loop.submitPrompt("Shared conversation. The following message is from player "
                    + guest.getGameProfile().getName() + " (" + guest.getUUID() + "), not your owner. "
                    + "Your owner allowed other players to chat with you. Reply to this player; "
                    + "your owner's action permissions still apply.\n" + request.text(), Venue.PANEL);
        }
    }

    /** 共享开关的镜像也发给主人;来客目录只含主人在场、身体在场且开放的同伴。 */
    public static void syncAll(MinecraftServer server) {
        CompanionRegistry registry = CompanionRegistry.get(server);
        List<UUID> online = new ArrayList<>();
        for (ServerPlayer viewer : server.getPlayerList().getPlayers()) {
            if (viewer instanceof NumenPlayer || !Presence.hasClient(viewer.getUUID())) continue;
            online.add(viewer.getUUID());
            List<SharedRosterPayload.Entry> rows = new ArrayList<>();
            for (UUID id : registry.all()) {
                CompanionRegistry.Entry entry = registry.find(id);
                boolean owned = entry.owner().equals(viewer.getUUID());
                if (owned || available(server, viewer.getUUID(), id))
                    rows.add(new SharedRosterPayload.Entry(id, entry.name(), owned, entry.shared(), entry.publicChat()));
            }
            rows.sort(Comparator.comparing(SharedRosterPayload.Entry::name).thenComparing(e -> e.uuid().toString()));
            if (!rows.equals(SENT.get(viewer.getUUID()))) {
                NumenNetwork.sendToPlayer(viewer, new SharedRosterPayload(List.copyOf(rows)));
                SENT.put(viewer.getUUID(), List.copyOf(rows));
            }
        }
        SENT.keySet().retainAll(online);
    }

    private static void cancel(MinecraftServer server, UUID companion) {
        ArrayDeque<Request> queue = PENDING.remove(companion);
        if (queue != null) for (Request request : queue) {
            ServerPlayer guest = server.getPlayerList().getPlayer(request.guest());
            if (guest != null) notice(guest, Keys.SHARING_DENIED);
        }
        Exchange exchange = ACTIVE.remove(companion);
        if (exchange != null) {
            ServerPlayer guest = server.getPlayerList().getPlayer(exchange.guest);
            if (guest != null) notice(guest, Keys.SHARING_DENIED);
            CompanionLoops.get(companion).ifPresent(loop -> {
                if (exchange.tag.equals(loop.conversation())) loop.inConversation(null);
            });
        }
    }

    private static void notice(ServerPlayer player, String key) { player.sendSystemMessage(Component.translatable(key)); }
}
