package com.laopi.numenpublic;

import com.dwinovo.numen.api.CompanionEvent;
import com.dwinovo.numen.api.NumenPlugins;
import com.dwinovo.numen.api.entity.CompanionRegistry;
import com.dwinovo.numen.api.entity.Companions;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.plugin.PluginRoster;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.api.DedicatedServerModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.minecraft.server.permissions.Permission.HasCommandLevel;
import net.minecraft.server.permissions.PermissionLevel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** 公共 AI 的服务端逻辑，只在专用服务器上运行（客户端装同一个 jar 时不会执行，也不需要 numen）。 */
public final class NumenPublic implements DedicatedServerModInitializer {
	public static final String MOD_ID = NumenPublicCommon.MOD_ID;
	public static final Logger LOG = LoggerFactory.getLogger(MOD_ID);
	private static final String NUMEN_VERSION = "0.1.5";

	/** 每轮请求附在 AI 身体状态里的说明，让它知道自己是公共的。 */
	private static final String PUBLIC_ROLE = String.join("\n",
		"<public_role>",
		"你是这个服务器所有玩家共享的公共 AI 玩家，没有专属主人；numen 里提到的“主人”是一个不在线的系统账号，不要去找它、跟随它或等它同意。",
		"玩家在公屏说的每句话都会以 <event kind=\"public_chat\" from=\"玩家名\" id=\"player@xxxxxx\" pos=\"x,y,z\" ...> 到达；mentioned=\"true\" 表示在叫你。",
		"你说出的文字会显示在公屏上，所有人都能看到；回答时点名对方（例如“Steve，……”）。玩家之间的闲聊与你无关时可以不说话。",
		"多人同时提要求时由你安排先后，告诉大家你的安排；需要跟随或给某个玩家东西时，用事件里的 id（例如 numen.move.follow(\"player@xxxxxx\")、先 numen.scan.entities 找到他再给）。",
		"任何玩家都能右键你直接打开背包存取物品、给你穿脱盔甲、换副手、切换你主手拿的快捷栏格子，所以背包和装备可能被别人改动；动手前以实际背包和装备为准，玩家给你穿上的装备不要随意脱掉。",
		"</public_role>");

	@Override
	public void onInitializeServer() {
		String numenVersion = FabricLoader.getInstance().getModContainer("numen")
			.map(m -> m.getMetadata().getVersion().getFriendlyString()).orElse(null);
		if (!NUMEN_VERSION.equals(numenVersion)) {
			throw new IllegalStateException("numen_public 服务端需要 numen " + NUMEN_VERSION + "，当前为 " + numenVersion);
		}
		PublicConfig.load();

		NumenPlugins.register(MOD_ID, PluginRoster.Unloading.NEEDS_RESTART, numen -> {
			numen.registerEventType(PublicChat.EVENT, false);
			numen.registerEventType(PublicControl.EVENT, false);
			numen.contributeBodyState(body -> PublicBot.isBot(body) ? PUBLIC_ROLE : "");
			numen.on(CompanionEvent.SPAWN, body -> {
				if (PublicBot.isBot(body)) {
					MinecraftServer server = body.level().getServer();
					// SPAWN 时大脑可能还没建好，下一 tick 再配置，并让所有人的面板名册出现它
					server.execute(() -> {
						PublicBot.configure(body);
						PublicPanel.refreshAll(server);
					});
				}
			});
		});

		ServerMessageEvents.CHAT_MESSAGE.register((message, sender, params) -> PublicChat.onChat(message, sender));
		UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> BotInventory.onUse(player, level, hand, entity));
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> PublicChat.forget(handler.getPlayer().getUUID()));
		ServerLifecycleEvents.SERVER_STARTED.register(server -> restoreAt = server.getTickCount() + 40);
		ServerTickEvents.END_SERVER_TICK.register(NumenPublic::tick);
		CommandRegistrationCallback.EVENT.register((dispatcher, registry, env) -> registerCommands(dispatcher));

		LOG.info("[numen-public] loaded, virtual owner {}", PublicBot.OWNER);
	}

	private static long restoreAt = -1;

	private static void tick(MinecraftServer server) {
		int now = server.getTickCount();
		if (restoreAt >= 0 && now >= restoreAt) {
			restoreAt = -1;
			try {
				PublicBot.restore(server);
			} catch (RuntimeException e) {
				LOG.error("[numen-public] 恢复公共 AI 失败", e);
			}
		}
		// 兜底：每 5 秒确认一次设置和回复订阅（幂等）
		if (now % 100 == 0) {
			NumenPlayer bot = PublicBot.body(server);
			if (bot != null) {
				PublicBot.configure(bot);
			}
		}
	}

	public static boolean isGameMaster(CommandSourceStack source) {
		return source.permissions().hasPermission(new HasCommandLevel(PermissionLevel.byId(2)));
	}

	public static boolean isGameMaster(ServerPlayer player) {
		return isGameMaster(player.createCommandSourceStack());
	}

	private static int stopCommand(CommandSourceStack src, String reason) {
		if (!PublicControl.stop(src.getServer(), src.getTextName(), reason)) {
			src.sendFailure(Component.literal("[numen-public] 公共 AI 不在世界里"));
			return 0;
		}
		return 1;
	}

	private static void registerCommands(CommandDispatcher<CommandSourceStack> dispatcher) {
		dispatcher.register(Commands.literal("numenpublic")
			.requires(NumenPublic::isGameMaster)
			.then(Commands.literal("setup").executes(ctx -> {
				CommandSourceStack src = ctx.getSource();
				// 玩家执行：在玩家位置；控制台执行：在主世界出生点
				ServerPlayer player = src.getPlayer();
				ServerLevel level = player != null ? player.level() : src.getServer().overworld();
				Vec3 at = player != null ? player.position() : Vec3.atBottomCenterOf(level.getRespawnData().pos());
				PublicBot.setup(src.getServer(), level, at, msg -> src.sendSuccess(() -> msg, true));
				return 1;
			}))
			.then(Commands.literal("ask").then(Commands.argument("text", StringArgumentType.greedyString()).executes(ctx -> {
				CommandSourceStack src = ctx.getSource();
				String text = StringArgumentType.getString(ctx, "text");
				boolean ok = PublicChat.deliver(src.getServer(), src.getPlayer(), src.getTextName(), text, true);
				if (ok) {
					src.sendSuccess(() -> Component.literal("[numen-public] 已交给公共 AI"), false);
				} else {
					src.sendFailure(Component.literal("[numen-public] 公共 AI 不在世界里"));
				}
				return ok ? 1 : 0;
			})))
			.then(Commands.literal("stop")
				.executes(ctx -> stopCommand(ctx.getSource(), ""))
				.then(Commands.argument("reason", StringArgumentType.greedyString())
					.executes(ctx -> stopCommand(ctx.getSource(), StringArgumentType.getString(ctx, "reason")))))
			.then(Commands.literal("resume").executes(ctx -> {
				CommandSourceStack src = ctx.getSource();
				if (PublicBot.body(src.getServer()) == null) {
					src.sendFailure(Component.literal("[numen-public] 公共 AI 不在世界里"));
					return 0;
				}
				if (!PublicControl.resume(src.getServer(), src.getTextName())) {
					src.sendFailure(Component.literal("[numen-public] 公共 AI 没有处于叫停状态"));
					return 0;
				}
				src.sendSuccess(() -> Component.literal("[numen-public] 公共 AI 已恢复，会处理叫停期间攒下的消息"), true);
				return 1;
			}))
			.then(Commands.literal("status").executes(ctx -> {
				CommandSourceStack src = ctx.getSource();
				MinecraftServer server = src.getServer();
				Map.Entry<UUID, CompanionRegistry.Entry> e = PublicBot.entry(server);
				NumenPlayer bot = PublicBot.body(server);
				String text;
				if (e == null) {
					text = "还没有公共 AI，用 /numenpublic setup 在你的位置创建";
				} else {
					text = "公共 AI " + e.getValue().name() + " uuid=" + e.getKey()
						+ (bot == null ? " 不在世界里" + (e.getValue().removed() ? "（已移除：" + e.getValue().removedFor() + "）" : "")
							: " 在 " + bot.level().dimension().identifier() + " " + bot.getBlockX() + "," + bot.getBlockY() + "," + bot.getBlockZ()
								+ (PublicControl.stopped(server) ? "，已被叫停（/numenpublic resume 恢复）" : ""));
				}
				String msg = text;
				src.sendSuccess(() -> Component.literal("[numen-public] " + msg), false);
				return 1;
			}))
			.then(Commands.literal("remove").executes(ctx -> {
				CommandSourceStack src = ctx.getSource();
				NumenPlayer bot = PublicBot.body(src.getServer());
				if (bot == null) {
					src.sendFailure(Component.literal("[numen-public] 公共 AI 不在世界里"));
					return 0;
				}
				Companions.dismiss(src.getServer(), bot);
				PublicPanel.refreshAll(src.getServer());
				src.sendSuccess(() -> Component.literal("[numen-public] 公共 AI 已收回，/numenpublic setup 可再叫回来"), true);
				return 1;
			})));
	}
}
