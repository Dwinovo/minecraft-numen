package com.dwinovo.numen.api.client.agent;

import net.minecraft.util.Util;

import java.net.URI;
import java.util.HashSet;
import java.util.Set;

/**
 * 接进来的 MCP 服务器要 OAuth 授权时,谁去开浏览器:授权网址作为那台服务器状态的一项出现在表里
 * ({@link ClientLibraries.McpClientRow#authUrl}),由<b>让它接上的那一台</b>去开,不会无端弹出浏览器。
 * 连接的状态一变({@code ClientMcp} 的 {@code changed}),界面重读这张表,表一换 {@link #onServers} 就看一遍等着的那几台。
 * 授权完成后的回调网址回到这台电脑:回环地址直接接住,接不住时主人把地址栏的网址贴回设置页。
 *
 * <p>线程:客户端主线程。
 */
public final class McpAuthPrompt {

    /** 这台电脑刚让它接上、可能要授权的那几台。授权网址开过、或者它不需要授权了,就不再等。 */
    private static final Set<String> EXPECTING = new HashSet<>();

    private McpAuthPrompt() {}

    /** 这台电脑让这台接上了(新建、启用、重试):它要授权的话,网址来时由这台电脑开。 */
    public static void expect(String server) {
        EXPECTING.add(server);
    }

    /** 接进来的 MCP 服务器的表换成了新的。 */
    static void onServers() {
        EXPECTING.removeIf(name -> {
            ClientLibraries.McpClientRow row = ClientLibraries.mcpClients().stream()
                    .filter(r -> r.name().equals(name)).findFirst().orElse(null);
            if (row == null) {
                return true;
            }
            if (row.authUrl() != null) {
                Util.getPlatform().openUri(URI.create(row.authUrl()));
                return true;
            }
            return switch (row.status()) {
                case CONNECTED, FAILED, DISABLED -> true;
                case CONNECTING, AUTHORIZING -> false;
            };
        });
    }

    /** 断线:等着的都不算了。 */
    static void clear() {
        EXPECTING.clear();
    }
}
