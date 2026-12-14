package com.dwinovo.numen.api.client;

import com.dwinovo.numen.api.client.seat.ClientSeats;
import com.dwinovo.numen.api.data.ModLanguageData.Keys;
import com.dwinovo.numen.api.network.payload.TokenOrderPayload;
import com.dwinovo.numen.api.network.payload.TokenOrderPayload.Order;
import com.dwinovo.numen.mcp.server.McpToken;
import com.dwinovo.numen.mcp.server.McpTokens;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * {@code /numen token …} 落在主人这台电脑上的那一步:发、列、作废外部大脑端点的令牌。这一行由服务端解析好送来
 * ({@link TokenOrderPayload}),令牌库在这台电脑上,只认这位主人自己的令牌;结果写在聊天栏里。
 */
public final class ClientTokens {

    /** 聊天里显示令牌明文的前几个字符。 */
    private static final int SHOWN = McpTokens.PREFIX.length() + 6;

    private ClientTokens() {}

    /** 网络处理体,客户端主线程。 */
    public static void carryOut(TokenOrderPayload p) {
        var external = ClientSeats.services().external();
        McpTokens tokens = external.tokens();
        var broken = tokens.unavailable();
        if (broken.isPresent()) {
            say(Component.translatable(Keys.COMMAND_TOKEN_UNAVAILABLE, broken.get().file().toString(),
                    broken.get().reason()));
            return;
        }
        UUID me = Minecraft.getInstance().player.getUUID();
        switch (p.order()) {
            case Order.Create create -> {
                issue(tokens, me, create);
                if (!external.enabled()) {
                    say(Component.translatable(Keys.COMMAND_TOKEN_ENDPOINT_OFF));
                }
            }
            case Order.Mine mine -> list(tokens.ownedBy(me));
            case Order.Revoke revoke -> say(Component.translatable(tokens.revoke(me, revoke.id())
                    ? Keys.COMMAND_TOKEN_REVOKED : Keys.COMMAND_TOKEN_NOT_FOUND, revoke.id()));
        }
    }

    /** 发一张:明文只在这一刻有,整把进剪贴板,聊天里只露前几个字符。 */
    private static void issue(McpTokens tokens, UUID me, Order.Create create) {
        McpToken.Scope scope = create.only().isEmpty() ? McpToken.Scope.ALL : McpToken.Scope.of(Set.copyOf(create.only()));
        McpTokens.Issued issued = tokens.issue(me, create.role(), scope, "",
                create.days() == 0 ? 0 : TimeUnit.DAYS.toMillis(create.days()));
        Minecraft.getInstance().keyboardHandler.setClipboard(issued.secret());
        say(Component.translatable(Keys.COMMAND_TOKEN_ISSUED, issued.token().id(), word(issued.token().role()),
                scope(issued.token())));
        say(Component.translatable(Keys.COMMAND_TOKEN_COPIED, issued.secret().substring(0, SHOWN)));
    }

    private static void list(List<McpToken> mine) {
        if (mine.isEmpty()) {
            say(Component.translatable(Keys.COMMAND_TOKEN_LIST_NONE));
            return;
        }
        long now = System.currentTimeMillis();
        for (McpToken token : mine) {
            say(Component.translatable(Keys.COMMAND_TOKEN_ROW, token.id(), word(token.role()), scope(token),
                    expiry(token, now)));
        }
    }

    /** 身份写成命令里的那个词。 */
    private static String word(McpToken.Role role) {
        return role.name().toLowerCase(Locale.ROOT);
    }

    private static Component scope(McpToken token) {
        return token.scope().all() ? Component.translatable(Keys.COMMAND_TOKEN_SCOPE_ALL)
                : Component.translatable(Keys.COMMAND_TOKEN_SCOPE_SOME, token.scope().only().size());
    }

    private static Component expiry(McpToken token, long now) {
        if (token.expiresAt() == 0) {
            return Component.translatable(Keys.COMMAND_TOKEN_NEVER_EXPIRES);
        }
        return token.expired(now) ? Component.translatable(Keys.COMMAND_TOKEN_EXPIRED)
                : Component.translatable(Keys.COMMAND_TOKEN_EXPIRES_IN,
                        TimeUnit.MILLISECONDS.toHours(token.expiresAt() - now));
    }

    private static void say(Component line) {
        Minecraft.getInstance().gui.hud.getChat().addClientSystemMessage(line);
    }
}
