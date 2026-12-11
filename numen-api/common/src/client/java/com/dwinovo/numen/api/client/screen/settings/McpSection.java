package com.dwinovo.numen.api.client.screen.settings;

import com.dwinovo.numen.api.client.agent.ClientCompanions;
import com.dwinovo.numen.api.client.agent.ClientLibraries;
import com.dwinovo.numen.api.client.agent.McpAuthPrompt;
import com.dwinovo.numen.api.client.screen.Nb;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.NumenTheme;
import com.dwinovo.numen.api.client.ui.widget.UiRoot;
import com.dwinovo.numen.api.data.ModLanguageData;
import com.dwinovo.numen.api.mind.LibraryDesk;
import com.dwinovo.numen.mcp.client.McpConnections;
import com.dwinovo.numen.mcp.client.McpServerSpec;
import com.google.gson.JsonObject;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 工具扩展:接进来的 MCP 服务器(我们当客户端,给同伴的大脑加外部工具)。行首的点是连接状态,行尾开关是"连不连";
 * 悬停一行说全:地址、错误、带来的工具。页上还有一个"粘贴授权地址"(浏览器里授权完,把回调网址贴回来)。
 */
final class McpSection extends LibrarySection<ClientLibraries.McpClientRow> {

    McpSection(Host host) {
        super(host);
    }

    @Override
    String title() {
        return I18n.get("numen.settings.nav.mcp");
    }

    @Override
    protected void ask() {
        ClientCompanions.library().ask(LibraryDesk.MCP_CLIENT);
    }

    @Override
    protected LibraryListPanel<ClientLibraries.McpClientRow> makeList() {
        return new LibraryListPanel<ClientLibraries.McpClientRow>(
                ClientLibraries::mcpClients,
                h -> new LibraryListPanel.Row(h.name(), meta(h.base(), status(h)), h.status() == McpConnections.Status.FAILED, null),
                h -> Component.translatable("numen.mcp.delete_confirm", h.name()).getString(),
                h -> ClientCompanions.library().delete(LibraryDesk.MCP_CLIENT, h.id()),
                this::edit)
                .withList("numen.mcp.add", "numen.mcp.empty", () -> open(null, new McpFormPanel.Draft()))
                .withMenu(h -> updateMenu(LibraryDesk.MCP_CLIENT, h.base()))
                .withTitleAction(I18n.get("numen.mcp.paste_auth"), this::openPasteAuth)
                .withRowIcon(8, (surface, h, ix, iy, size) ->
                        surface.roundRect(ix + 1, iy + 1, 6, 6, 3f, dot(h), 0, 0f))
                .withRowToggle(
                        h -> h.status() != McpConnections.Status.DISABLED,
                        h -> {
                            var st = h.status();
                            // 连接中、等授权、已连接 → 断开;禁用、失败 → (重)连(失败的点一下即重试)
                            boolean on = st == McpConnections.Status.CONNECTED || st == McpConnections.Status.CONNECTING
                                    || st == McpConnections.Status.AUTHORIZING;
                            request(LibraryDesk.MCP_CLIENT, on ? LibraryDesk.DISCONNECT : LibraryDesk.CONNECT, h.base());
                            if (!on) {
                                McpAuthPrompt.expect(h.name());
                            }
                        })
                .following(LibraryDesk.MCP_CLIENT);
    }

    private static int dot(ClientLibraries.McpClientRow h) {
        NumenTheme.Colors c = HostThemeColors.current();
        return switch (h.status()) {
            case CONNECTED -> c.success();
            case CONNECTING, AUTHORIZING -> c.warning();
            case FAILED -> c.danger();
            case DISABLED -> c.textMuted();
        };
    }

    private static String status(ClientLibraries.McpClientRow h) {
        return switch (h.status()) {
            case CONNECTED -> I18n.get("numen.mcp.connected", h.toolCount());
            case CONNECTING -> I18n.get("numen.mcp.connecting");
            case AUTHORIZING -> I18n.get(ModLanguageData.Keys.MCP_WAITING_BROWSER);
            case FAILED -> I18n.get("numen.mcp.failed");
            case DISABLED -> I18n.get("numen.mcp.disabled");
        };
    }

    @Override
    protected List<Component> tooltip(ClientLibraries.McpClientRow h) {
        NumenTheme.Colors c = HostThemeColors.current();
        List<Component> lines = new ArrayList<>();
        lines.add(Component.literal(h.name()));
        var spec = h.spec();
        lines.add(Nb.colored(spec.url(), c.textSecondary()));
        if (h.status() == McpConnections.Status.FAILED && !h.error().isBlank()) {
            lines.add(Nb.colored(h.error(), c.danger()));
        } else if (!h.tools().isEmpty()) {
            lines.add(Nb.colored(String.join(", ", h.tools()), c.textSecondary()));
        }
        return lines;
    }

    // ---- 表单 ----

    /** 把这台的配置填进表单再打开:存下去是改这一条。 */
    private void edit(ClientLibraries.McpClientRow row) {
        var spec = row.spec();
        var d = new McpFormPanel.Draft();
        d.name = spec.name();
        d.service = spec.service();
        d.url = spec.url();
        d.headers = joinHeaders(spec.headers());
        open(row.id(), d);
    }

    /** 推进表单页:{@code editId} 为 {@code null} 是新建。 */
    private void open(String editId, McpFormPanel.Draft draft) {
        McpFormPanel form = new McpFormPanel(d -> {
            save(editId, d);
            host.pop();
        }, host::pop);
        host.push(new FormPage(host, title(), editId == null ? I18n.get("numen.mcp.add") : draft.name,
                new FormPage.Form() {
                    @Override public void build(int x, int y, int w, int h, UiRoot.Viewport window) {
                        form.open(draft);
                        form.build(x, y, w, h);
                    }
                    @Override public void render(IDrawSurface s, NumenTheme.Colors c, int mx, int my, long now) { form.render(s, c, mx, my, now); }
                    @Override public boolean mouseClicked(double mx, double my, int button) { return form.mouseClicked(mx, my, button); }
                    @Override public boolean keyPressed(int keyCode, int modifiers) { return form.keyPressed(keyCode, modifiers); }
                    @Override public boolean charTyped(char ch) { return form.charTyped(ch); }
                }));
    }

    /** 推进"粘贴授权地址"那一页。 */
    private void openPasteAuth() {
        McpAuthFormPanel form = new McpAuthFormPanel(url -> {
            JsonObject body = new JsonObject();
            body.addProperty("url", url);
            ClientCompanions.library().request(LibraryDesk.MCP_CLIENT, LibraryDesk.AUTH, body);
            host.pop();
        }, host::pop);
        host.push(new FormPage(host, title(), I18n.get("numen.mcp.auth_title"),
                new FormPage.Form() {
                    @Override public void build(int x, int y, int w, int h, UiRoot.Viewport window) {
                        form.open();
                        form.build(x, y, w, h);
                    }
                    @Override public void render(IDrawSurface s, NumenTheme.Colors c, int mx, int my, long now) { form.render(s, c, mx, my, now); }
                    @Override public boolean mouseClicked(double mx, double my, int button) { return form.mouseClicked(mx, my, button); }
                    @Override public boolean keyPressed(int keyCode, int modifiers) { return form.keyPressed(keyCode, modifiers); }
                    @Override public boolean charTyped(char ch) { return form.charTyped(ch); }
                }));
    }

    private static void save(String editId, McpFormPanel.Draft d) {
        String name = d.name.trim();
        String url = d.url.trim();
        String service = d.service.trim();
        // 改的时候保留这台原来的"连不连"与手写在文件里的客户端 ID:改一下配置不该顺手翻开关、丢设置
        boolean connect = true;
        String clientId = "";
        if (editId != null) {
            var original = ClientLibraries.mcpClients().stream().filter(h -> h.id().equals(editId)).findFirst();
            connect = original.map(ClientLibraries.McpClientRow::connect).orElse(true);
            clientId = original.map(h -> h.spec().clientId()).orElse("");
        }
        McpServerSpec spec = new McpServerSpec(name, url, parseHeaders(d.headers), service, clientId, connect, 20, 120);
        JsonObject body = spec.toJson();
        // 改的是已有的那一条:id 不变,名字随正文存进去
        if (editId != null) {
            body.addProperty("id", editId);
        }
        ClientCompanions.library().put(LibraryDesk.MCP_CLIENT, body);
        McpAuthPrompt.expect(name);
    }

    /** 把请求头 "Name: Value; Name2: Value2"(分号或换行分隔)读成一张表。 */
    private static Map<String, String> parseHeaders(String line) {
        String s = line == null ? "" : line.trim();
        if (s.isEmpty()) return Map.of();
        Map<String, String> out = new LinkedHashMap<>();
        for (String part : s.split("[;\\n]")) {
            String p = part.trim();
            int i = p.indexOf(':');
            if (i <= 0) continue;
            String k = p.substring(0, i).trim();
            String v = p.substring(i + 1).trim();
            if (!k.isEmpty() && !v.isEmpty()) out.put(k, v);
        }
        return Map.copyOf(out);
    }

    /** {@link #parseHeaders} 的反向:把请求头写回编辑框里的那一行。 */
    private static String joinHeaders(Map<String, String> m) {
        if (m == null || m.isEmpty()) return "";
        StringBuilder b = new StringBuilder();
        for (var e : m.entrySet()) {
            if (b.length() > 0) b.append("; ");
            b.append(e.getKey()).append(": ").append(e.getValue());
        }
        return b.toString();
    }
}
