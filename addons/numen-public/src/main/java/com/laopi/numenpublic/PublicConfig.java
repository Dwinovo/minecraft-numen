package com.laopi.numenpublic;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.loader.api.FabricLoader;

/** config/numen_public.json，缺字段时用默认值，启动时写回补全。 */
public final class PublicConfig {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
	private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("numen_public.json");

	/** 公共 AI 的名字，也是公屏里“点名”的关键词。 */
	public String botName = "bot";
	/** 绑定的模型连接（config/numen/server/provider/local/deepseek.json）。 */
	public String provider = "local:deepseek";
	/** 同一玩家两条公屏消息之间的最短间隔，避免刷屏烧 token。 */
	public long chatCooldownMs = 2000;
	/** 单条消息最多转交给 AI 的字符数。 */
	public int maxMessageChars = 256;
	/** 右键打开背包、以及背包界面保持打开的最大距离（格）。 */
	public double openDistance = 8.0;
	/** 主动性 1-10：1 表示每条消息都会唤醒 AI。 */
	public int initiative = 1;
	/** 是否把 AI 的回复广播到公屏。 */
	public boolean broadcastReplies = true;
	/** 非 OP 是否允许召唤个人伙伴。 */
	public boolean allowPersonalCompanions = false;
	/** 谁能在 numen 面板（N 工作台 / Y 对话框）里看公共 AI 的思考过程：all / ops / none。需要客户端装 numen。 */
	public String shareThinking = "all";
	/** 在面板里对公共 AI 打字时，是否当作公屏点名交给它（并在公屏回显）。 */
	public boolean panelChat = true;
	/** numen 默认不肯从高处落到耕地上（怕踩坏）。设成 false 就让它可以踩，但会真的踩坏农田和作物。 */
	public boolean botAvoidsFarmland = false;

	private static PublicConfig current = new PublicConfig();

	public static PublicConfig get() {
		return current;
	}

	public static void load() {
		PublicConfig loaded = null;
		try {
			if (Files.exists(FILE)) {
				loaded = GSON.fromJson(Files.readString(FILE, StandardCharsets.UTF_8), PublicConfig.class);
			}
		} catch (IOException | RuntimeException e) {
			NumenPublic.LOG.error("[numen-public] 读取 {} 失败，使用默认配置", FILE, e);
		}
		current = loaded == null ? new PublicConfig() : loaded;
		current.initiative = Math.max(1, Math.min(10, current.initiative));
		String share = current.shareThinking == null ? "" : current.shareThinking.strip().toLowerCase(java.util.Locale.ROOT);
		current.shareThinking = switch (share) {
			case "all", "ops", "none" -> share;
			default -> "all";
		};
		try {
			Files.writeString(FILE, GSON.toJson(current), StandardCharsets.UTF_8);
		} catch (IOException e) {
			NumenPublic.LOG.warn("[numen-public] 写回 {} 失败", FILE, e);
		}
	}
}
