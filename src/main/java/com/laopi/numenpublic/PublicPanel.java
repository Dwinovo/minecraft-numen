package com.laopi.numenpublic;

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
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * 让装了 numen 客户端的玩家在 numen 自带面板里看到公共 AI：
 * N 键工作台 / Y 键对话框里显示它的思考过程、工具调用和历史记录。
 */
public final class PublicPanel {
	private PublicPanel() {
	}

	private static String mode() {
		String m = PublicConfig.get().shareThinking;
		return m == null ? "all" : m.toLowerCase(Locale.ROOT);
	}

	/** 这个玩家能不能在面板里看到公共 AI（必须装了 numen 客户端）。 */
	public static boolean canView(ServerPlayer p) {
		if (p == null || p instanceof NumenPlayer || !Presence.hasClient(p.getUUID())) {
			return false;
		}
		return switch (mode()) {
			case "all" -> true;
			case "ops" -> NumenPublic.isGameMaster(p);
			default -> false;
		};
	}

	public static List<ServerPlayer> viewers(MinecraftServer server) {
		List<ServerPlayer> out = new ArrayList<>();
		for (ServerPlayer p : server.getPlayerList().getPlayers()) {
			if (canView(p)) {
				out.add(p);
			}
		}
		return out;
	}

	/** 公共 AI 大脑的推送链路：思考流广播给所有能看的玩家。 */
	public static CompanionLoops.Link broadcastLink(MinecraftServer server) {
		return new CompanionLoops.Link() {
			@Override
			public boolean hasClient() {
				for (ServerPlayer p : server.getPlayerList().getPlayers()) {
					if (canView(p)) {
						return true;
					}
				}
				return false;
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
				// 回复由 PublicBot 统一广播到公屏
			}

			@Override
			public void activities(Map<UUID, LoopStatus.Doing> doing) {
			}
		};
	}

	/** 玩家客户端就绪后补发一次公共 AI 的当前状态（正在想什么、待办等）。 */
	public static void sendSnapshot(MinecraftServer server, ServerPlayer player) {
		if (!canView(player)) {
			return;
		}
		CompanionLoops.sendSnapshots(PublicBot.OWNER, new CompanionLoops.Link() {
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

	/** 发给玩家的伙伴名册里追加公共 AI，这样 R 轮盘 / N / Y 都能选到它。 */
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
		out.add(new CompanionListPayload.Entry(e.getKey(), e.getValue().name(), body != null && body.isCreative(), e.getValue().removedFor()));
		return new CompanionListPayload(list.worldId(), out);
	}

	/** 公共 AI 出现 / 收回后，刷新所有在线玩家的名册。 */
	public static void refreshAll(MinecraftServer server) {
		for (ServerPlayer p : server.getPlayerList().getPlayers()) {
			if (p instanceof NumenPlayer || !Presence.hasClient(p.getUUID())) {
				continue;
			}
			Companions.syncRosterToOwner(server, p);
			sendSnapshot(server, p);
		}
	}

	/** 面板里翻历史：公共 AI 的会话存在虚拟主人名下。 */
	public static boolean history(ServerPlayer player, long requestId, String conversation, String cursor, int limit) {
		MinecraftServer server = player.level().getServer();
		Map.Entry<UUID, CompanionRegistry.Entry> e = PublicBot.entry(server);
		if (e == null || !e.getKey().toString().equals(conversation) || !canView(player)) {
			return false;
		}
		Conversations rooms = Conversations.of(server, PublicBot.OWNER);
		Conversation conv = rooms.find(conversation);
		if (conv == null) {
			NumenNetwork.sendToPlayer(player, new HistoryPagePayload(requestId, conversation, "[]", "", false));
			return true;
		}
		History.page(rooms, conv, cursor, Math.max(1, Math.min(60, limit)))
			.thenAccept(page -> NumenNetwork.sendToPlayer(player, HistoryPagePayload.of(requestId, conversation, page)));
		return true;
	}

	/** 面板里看公共 AI 的身体状态（背包、血量、饱食度等）。 */
	public static boolean state(ServerPlayer player, UUID companion) {
		NumenPlayer bot = NumenPlayer.findByUuid(player.level().getServer(), companion);
		if (!PublicBot.isBot(bot) || !canView(player)) {
			return false;
		}
		NumenNetwork.sendToPlayer(player, RequestStatePayload.snapshot(bot));
		return true;
	}

	/**
	 * 面板里对公共 AI 的操作：打字 → 当作公屏点名；停止 → 仅 OP。
	 * @return true 表示已处理，numen 原逻辑（会因“不是你的伙伴”拒绝）不再执行
	 */
	public static boolean route(MinecraftServer server, UUID who, OwnerInput input) {
		if (PublicBot.isOwner(who)) {
			return false;
		}
		Map.Entry<UUID, CompanionRegistry.Entry> e = PublicBot.entry(server);
		if (e == null) {
			return false;
		}
		String botConversation = e.getKey().toString();
		ServerPlayer player = server.getPlayerList().getPlayer(who);
		if (player == null) {
			return false;
		}
		if (input instanceof OwnerInput.Say say && botConversation.equals(say.conversation())) {
			if (!PublicConfig.get().panelChat) {
				player.sendSystemMessage(Component.literal("[numen-public] 请在公屏和公共 AI 说话"));
				return true;
			}
			PublicChat.fromPanel(player, say.text());
			return true;
		}
		if (input instanceof OwnerInput.Stop stop && botConversation.equals(stop.conversation())) {
			if (NumenPublic.isGameMaster(player)) {
				Conversations rooms = Conversations.of(server, PublicBot.OWNER);
				rooms.abort(rooms.of(e.getKey()));
				NumenPublic.LOG.info("[numen-public] {} 在面板里叫停了公共 AI", player.getGameProfile().name());
			} else {
				player.sendSystemMessage(Component.literal("[numen-public] 只有 OP 能叫停公共 AI"));
			}
			return true;
		}
		return false;
	}
}
