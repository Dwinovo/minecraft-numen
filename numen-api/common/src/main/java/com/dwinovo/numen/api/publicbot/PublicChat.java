package com.dwinovo.numen.api.publicbot;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.event.NumenEvents;
import com.dwinovo.numen.api.sdk.EntityLabel;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.PlayerChatMessage;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 公屏说话 → 公共 AI 的 {@code public_chat} 事件。
 *
 * <p>公共 AI 没有主人,所以请求不来自某个人的面板,而来自公屏:谁说了什么,以事件交给她,事件里带着说话人、位置、
 * 距离与"有没有点她的名"。点名的消息打断她手上正在跑的脚本(身体上的活继续),闲聊只排队等下一轮。
 *
 * <p>线程:服务端主线程。
 */
public final class PublicChat {

    /** 公屏消息的事件名。 */
    public static final String EVENT = "public_chat";

    /** 同一位玩家两条消息之间的最短间隔,免得刷屏烧 token。 */
    private static final long COOLDOWN_MS = 2000;
    /** 单条消息最多交给她的字符数,超了截断。 */
    private static final int MAX_CHARS = 256;

    private static final Map<UUID, Long> LAST = new ConcurrentHashMap<>();

    private PublicChat() {
    }

    /** 公屏上的一句话。 */
    public static void onChat(PlayerChatMessage message, ServerPlayer sender) {
        if (sender == null || sender instanceof NumenPlayer) {
            return;
        }
        if (cooled(sender.getUUID())) {
            return;
        }
        deliver(sender.level().getServer(), sender, sender.getGameProfile().name(), message.signedContent(), false);
    }

    /** 面板(N/Y)里对她打的字:按点名处理,并在公屏回显,让别人知道她在回答谁。 */
    public static void fromPanel(ServerPlayer sender, String raw) {
        String text = raw == null ? "" : raw.strip();
        if (text.isEmpty()) {
            return;
        }
        if (cooled(sender.getUUID())) {
            sender.sendSystemMessage(Component.translatable(
                    com.dwinovo.numen.api.data.ModLanguageData.Keys.NOTICE_PUBLIC_TOO_FAST));
            return;
        }
        MinecraftServer server = sender.level().getServer();
        if (!deliver(server, sender, sender.getGameProfile().name(), text, true)) {
            sender.sendSystemMessage(Component.translatable(
                    com.dwinovo.numen.api.data.ModLanguageData.Keys.NOTICE_PUBLIC_ABSENT));
            return;
        }
        NumenPlayer bot = PublicBot.body(server);
        String botName = bot != null ? bot.getName().getString() : "";
        String shown = text.length() > MAX_CHARS ? text.substring(0, MAX_CHARS) + "…" : text;
        server.sendSystemMessage(Component.translatable(
                com.dwinovo.numen.api.data.ModLanguageData.Keys.PUBLIC_PANEL_ECHO,
                sender.getGameProfile().name(), botName, shown));
    }

    /**
     * 把一句话作为 {@code public_chat} 交给她。
     *
     * @param sender 说话的玩家,控制台为 {@code null}
     * @param forceMention 强制按"点名"处理
     * @return 送到了没有——她不在世界里就是没有
     */
    public static boolean deliver(MinecraftServer server, ServerPlayer sender, String fromName, String raw,
                                  boolean forceMention) {
        NumenPlayer bot = PublicBot.body(server);
        if (bot == null || bot.isRemoved() || bot.isDeadOrDying() || raw == null) {
            return false;
        }
        String text = raw.strip();
        if (text.isEmpty()) {
            return false;
        }
        if (text.length() > MAX_CHARS) {
            text = text.substring(0, MAX_CHARS) + "…";
        }
        boolean mentioned = forceMention || mentions(text, bot.getName().getString());

        Map<String, String> attrs = new LinkedHashMap<>();
        attrs.put("from", fromName);
        if (sender != null) {
            attrs.put("id", "player@" + EntityLabel.code(sender.getUUID()));
            attrs.put("dimension", sender.level().dimension().identifier().toString());
            attrs.put("pos", sender.getBlockX() + "," + sender.getBlockY() + "," + sender.getBlockZ());
            if (sender.level() == bot.level()) {
                attrs.put("distance", String.valueOf(Math.round(sender.distanceTo(bot))));
            }
        }
        attrs.put("mentioned", String.valueOf(mentioned));
        try {
            NumenEvents.emit(bot, EVENT, attrs, text, mentioned);
            return true;
        } catch (RuntimeException e) {
            com.dwinovo.numen.api.Constants.LOG.warn("[numen-public] 公屏消息没能交给她", e);
            return false;
        }
    }

    /** 玩家下线:忘掉他的冷却。 */
    public static void forget(UUID player) {
        LAST.remove(player);
    }

    private static boolean cooled(UUID player) {
        long now = System.currentTimeMillis();
        Long last = LAST.get(player);
        if (last != null && now - last < COOLDOWN_MS) {
            return true;
        }
        LAST.put(player, now);
        return false;
    }

    /** 文本里有没有点她的名(整词匹配,允许前面带 @)。 */
    static boolean mentions(String text, String botName) {
        if (botName == null || botName.isEmpty()) {
            return false;
        }
        String t = text.toLowerCase(Locale.ROOT);
        String n = botName.toLowerCase(Locale.ROOT);
        int i = t.indexOf(n);
        while (i >= 0) {
            boolean leftOk = i == 0 || !Character.isLetterOrDigit(t.charAt(i - 1)) || t.charAt(i - 1) == '@';
            int end = i + n.length();
            boolean rightOk = end >= t.length() || !Character.isLetterOrDigit(t.charAt(end));
            if (leftOk && rightOk) {
                return true;
            }
            i = t.indexOf(n, i + 1);
        }
        return false;
    }
}
