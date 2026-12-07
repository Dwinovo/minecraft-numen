package com.dwinovo.numen.api.publicbot;

import com.dwinovo.numen.api.agent.conversation.Conversation;
import com.dwinovo.numen.api.agent.loop.LoopStatus;
import com.dwinovo.numen.api.brain.CompanionLoops;
import com.dwinovo.numen.api.brain.Conversations;
import com.dwinovo.numen.api.brain.Feed;
import com.dwinovo.numen.api.brain.History;
import com.dwinovo.numen.api.brain.OwnerInput;
import com.dwinovo.numen.api.brain.Presence;
import com.dwinovo.numen.api.brain.Venue;
import com.dwinovo.numen.api.entity.CompanionRegistry;
import com.dwinovo.numen.api.entity.Companions;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.network.NumenNetwork;
import com.dwinovo.numen.api.network.payload.CompanionListPayload;
import com.dwinovo.numen.api.network.payload.FeedPayload;
import com.dwinovo.numen.api.network.payload.HistoryPagePayload;
import com.dwinovo.numen.api.network.payload.RequestStatePayload;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 公共 AI 在 numen 自带面板(N 工作台 / Y 对话框)里的样子:她的思考流与状态推给每一位装了 numen 客户端的玩家,
 * 名册里也能选到她。
 *
 * <p>私人同伴的推送只发给她的主人({@code Replies.link});公共 AI 没有主人,所以改发给所有能看的人——这是公共模式
 * 与单主人模式唯一的分叉点,分叉在引擎里,不再由外部 Mixin 改 {@code Replies} 的返回值。
 *
 * <p>线程:服务端主线程。
 */
public final class PublicPanel {

    private PublicPanel() {
    }

    /** 这个玩家能不能在面板里看到公共 AI:装了 numen 客户端,且自己不是同伴身体。 */
    public static boolean canView(ServerPlayer player) {
        return player != null && !(player instanceof NumenPlayer) && Presence.hasClient(player.getUUID());
    }

    /** 现在能看到公共 AI 的玩家。 */
    public static List<ServerPlayer> viewers(MinecraftServer server) {
        List<ServerPlayer> out = new ArrayList<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (canView(p)) {
                out.add(p);
            }
        }
        return out;
    }

    /** 公共 AI 大脑的推送链路:思考流广播给所有能看的玩家。 */
    public static CompanionLoops.Link broadcastLink(MinecraftServer server) {
        return new CompanionLoops.Link() {
            @Override
            public boolean hasClient() {
                return !viewers(server).isEmpty();
            }

            @Override
            public void send(UUID companion, List<Feed> events) {
                List<ServerPlayer> to = viewers(server);
                if (to.isEmpty()) {
                    return;
                }
                FeedPayload payload = FeedPayload.of(companion, events);
                for (ServerPlayer p : to) {
                    NumenNetwork.sendToPlayer(p, payload);
                }
            }

            @Override
            public void said(UUID companion, String said, Venue venue, String conversation) {
                // 她的话由公屏统一广播,面板不再单独收一遍
            }

            @Override
            public void activities(Map<UUID, LoopStatus.Doing> doing) {
                // 公共 AI 的活动不占玩家的动作条
            }
        };
    }

    /** 玩家的客户端就绪后补发一次她的当前状态(正在想什么、待办等)。 */
    public static void sendSnapshot(MinecraftServer server, ServerPlayer player) {
        if (!canView(player)) {
            return;
        }
        CompanionLoops.sendSnapshots(PublicOwner.UUID, new CompanionLoops.Link() {
            @Override
            public boolean hasClient() {
                return true;
            }

            @Override
            public void send(UUID companion, List<Feed> events) {
                NumenNetwork.sendToPlayer(player, FeedPayload.of(companion, events));
            }

            @Override
            public void said(UUID companion, String said, Venue venue, String conversation) {
            }

            @Override
            public void activities(Map<UUID, LoopStatus.Doing> doing) {
            }
        });
    }

    /** 发出去的名册里追加公共 AI,这样 R 轮盘 / N / Y 都能选到她。 */
    public static CustomPacketPayload withBot(ServerPlayer target, CustomPacketPayload payload) {
        if (!(payload instanceof CompanionListPayload list) || !canView(target)) {
            return payload;
        }
        MinecraftServer server = target.level().getServer();
        Map.Entry<UUID, CompanionRegistry.Entry> e = PublicBot.entry(server);
        if (e == null || e.getValue().removed() || list.companions().size() >= CompanionListPayload.MAX) {
            return payload;
        }
        for (CompanionListPayload.Entry c : list.companions()) {
            if (c.uuid().equals(e.getKey())) {
                return payload;
            }
        }
        NumenPlayer body = NumenPlayer.findByUuid(server, e.getKey());
        List<CompanionListPayload.Entry> out = new ArrayList<>(list.companions());
        out.add(new CompanionListPayload.Entry(e.getKey(), e.getValue().name(), body != null && body.isCreative(),
                e.getValue().removedFor()));
        return new CompanionListPayload(list.worldId(), out);
    }

    /** 她出现 / 被收回之后,刷新所有在线玩家的名册。 */
    public static void refreshAll(MinecraftServer server) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (p instanceof NumenPlayer || !Presence.hasClient(p.getUUID())) {
                continue;
            }
            Companions.syncRosterToOwner(server, p);
            sendSnapshot(server, p);
        }
    }

    /** 面板里翻她的历史:会话存在虚拟主人名下。 */
    public static boolean history(ServerPlayer player, long requestId, String conversation, String cursor, int limit) {
        MinecraftServer server = player.level().getServer();
        Map.Entry<UUID, CompanionRegistry.Entry> e = PublicBot.entry(server);
        if (e == null || !e.getKey().toString().equals(conversation) || !canView(player)) {
            return false;
        }
        Conversations rooms = Conversations.of(server, PublicOwner.UUID);
        Conversation conv = rooms.find(conversation);
        if (conv == null) {
            NumenNetwork.sendToPlayer(player, new HistoryPagePayload(requestId, conversation, "[]", "", false));
            return true;
        }
        History.page(rooms, conv, cursor, Math.max(1, Math.min(60, limit)))
                .thenAccept(page -> NumenNetwork.sendToPlayer(player, HistoryPagePayload.of(requestId, conversation, page)));
        return true;
    }

    /** 面板里看她的身体状态(背包、血量、饱食度等)。 */
    public static boolean state(ServerPlayer player, UUID companion) {
        NumenPlayer bot = NumenPlayer.findByUuid(player.level().getServer(), companion);
        if (!PublicBot.is(bot) || !canView(player)) {
            return false;
        }
        NumenNetwork.sendToPlayer(player, RequestStatePayload.snapshot(bot));
        return true;
    }

    /** 面板里对她做的事:打字当作公屏点名,停止按钮不生效(改用命令)。 */
    public static boolean route(MinecraftServer server, UUID who, OwnerInput input) {
        Map.Entry<UUID, CompanionRegistry.Entry> e = PublicBot.entry(server);
        if (e == null) {
            return false;
        }
        String conversation = e.getKey().toString();
        ServerPlayer player = server.getPlayerList().getPlayer(who);
        if (player == null) {
            return false;
        }
        if (input instanceof OwnerInput.Say say && conversation.equals(say.conversation())) {
            PublicChat.fromPanel(player, say.text());
            return true;
        }
        if (input instanceof OwnerInput.Stop stop && conversation.equals(stop.conversation())) {
            player.sendSystemMessage(Component.translatable(
                    com.dwinovo.numen.api.data.ModLanguageData.Keys.NOTICE_PUBLIC_STOP_BY_COMMAND));
            return true;
        }
        return false;
    }
}
