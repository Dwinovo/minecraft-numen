package com.laopi.numenpublic;

import com.dwinovo.numen.api.agent.loop.LoopEvent;
import com.dwinovo.numen.api.brain.CompanionLoop;
import com.dwinovo.numen.api.brain.CompanionLoops;
import com.dwinovo.numen.api.brain.OwnerPrefs;
import com.dwinovo.numen.api.brain.Slot;
import com.dwinovo.numen.api.entity.CompanionRegistry;
import com.dwinovo.numen.api.entity.Companions;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.permission.Permission;
import com.dwinovo.numen.permission.Mode;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/** 公共 AI：挂在一个不对应任何真人的虚拟主人名下。 */
public final class PublicBot {
	/** 固定的虚拟主人，numen 里所有“按主人”的数据（权限、偏好、计费）都记在它名下。 */
	public static final UUID OWNER = UUID.nameUUIDFromBytes("numen_public:server-owner".getBytes(StandardCharsets.UTF_8));

	private static final Set<CompanionLoop> SUBSCRIBED = Collections.newSetFromMap(new WeakHashMap<>());

	private PublicBot() {
	}

	public static boolean isOwner(UUID owner) {
		return OWNER.equals(owner);
	}

	public static boolean isBot(NumenPlayer body) {
		return body != null && OWNER.equals(body.getOwnerUuid());
	}

	/** 注册表里属于虚拟主人的那一条（只取第一条）。 */
	public static Map.Entry<UUID, CompanionRegistry.Entry> entry(MinecraftServer server) {
		for (Map.Entry<UUID, CompanionRegistry.Entry> e : CompanionRegistry.get(server).ownedBy(OWNER)) {
			return e;
		}
		return null;
	}

	public static NumenPlayer body(MinecraftServer server) {
		Map.Entry<UUID, CompanionRegistry.Entry> e = entry(server);
		return e == null ? null : NumenPlayer.findByUuid(server, e.getKey());
	}

	/** 服务器启动后调用：把公共 AI 放回世界，并补齐设置。 */
	public static void restore(MinecraftServer server) {
		OwnerPrefs.of(server, OWNER).setInitiative(PublicConfig.get().initiative);
		Map.Entry<UUID, CompanionRegistry.Entry> e = entry(server);
		if (e == null) {
			NumenPublic.LOG.info("[numen-public] 还没有公共 AI，OP 可用 /zbot setup 创建");
			return;
		}
		if (e.getValue().removed()) {
			NumenPublic.LOG.warn("[numen-public] 公共 AI {} 处于移除状态：{}", e.getValue().name(), e.getValue().removedFor());
			return;
		}
		Companions.respawnAllOwnedBy(server, OWNER);
	}

	/** 在 at 的位置创建公共 AI；已存在则直接召回。 */
	public static void setup(MinecraftServer server, ServerLevel level, Vec3 at, Consumer<Component> reply) {
		Map.Entry<UUID, CompanionRegistry.Entry> existing = entry(server);
		String name = existing != null ? existing.getValue().name() : PublicConfig.get().botName;
		OwnerPrefs.of(server, OWNER).setInitiative(PublicConfig.get().initiative);
		Companions.summon(server, OWNER, name, level, at, arrival -> {
			NumenPlayer body = arrival.body();
			if (body == null) {
				reply.accept(Component.literal("[numen-public] 公共 AI " + name + " 没能出现："
					+ (arrival.refusal() == null ? "未知原因" : arrival.refusal().getString())));
				return;
			}
			configure(body);
			PublicPanel.refreshAll(server);
			reply.accept(Component.literal("[numen-public] 公共 AI " + body.getName().getString() + " 已就位"));
		});
	}

	/** 每次 bot 进入世界都调用一次，幂等。 */
	public static void configure(NumenPlayer body) {
		if (!isBot(body)) {
			return;
		}
		if (Permission.modeOf(body) != Mode.BYPASS) {
			Permission.setMode(body, Mode.BYPASS);
			NumenPublic.LOG.info("[numen-public] {} 权限模式设为 BYPASS（硬规则仍生效）", body.getName().getString());
		}
		CompanionLoops.get(body.getUUID()).ifPresent(loop -> {
			if (loop.bound(Slot.PROVIDER) == null) {
				loop.bind(Slot.PROVIDER, PublicConfig.get().provider);
			}
			subscribe(body.level().getServer(), loop);
		});
	}

	private static void subscribe(MinecraftServer server, CompanionLoop loop) {
		synchronized (SUBSCRIBED) {
			if (!SUBSCRIBED.add(loop)) {
				return;
			}
		}
		loop.subscribe(event -> {
			if (event instanceof LoopEvent.ToolStarted started) {
				PublicStatus.onToolStarted(started.call());
				return;
			}
			if (event instanceof LoopEvent.AssistantMessage message && PublicConfig.get().broadcastReplies) {
				String said = message.turn().content() == null ? "" : message.turn().content().strip();
				if (!said.isEmpty()) {
					server.execute(() -> broadcast(server, said));
				}
			}
		});
	}

	private static void broadcast(MinecraftServer server, String said) {
		NumenPlayer body = body(server);
		String name = body != null ? body.getName().getString() : PublicConfig.get().botName;
		Component line = Component.literal("<" + name + "> " + said);
		for (ServerPlayer p : server.getPlayerList().getPlayers()) {
			// 不发给假玩家：否则 bot 会把自己的话当成系统消息再“听”一遍；
			// 装了 numen 客户端的玩家已经通过思考流在聊天栏看到 mod 消息，不再重复发公屏
			if (!(p instanceof NumenPlayer) && !PublicPanel.canView(p)) {
				p.sendSystemMessage(line);
			}
		}
		server.sendSystemMessage(line);
	}
}
