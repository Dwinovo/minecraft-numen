package com.dwinovo.numen.api.client.screen.settings;

import com.dwinovo.numen.api.agent.balance.BalanceResult;
import com.dwinovo.numen.api.agent.balance.BalanceRow;
import com.dwinovo.numen.api.agent.llm.ProviderLibrary;
import com.dwinovo.numen.api.client.agent.ClientCompanions;
import com.dwinovo.numen.api.client.agent.ClientLibraries;
import com.dwinovo.numen.api.client.agent.LibraryTables;
import com.dwinovo.numen.api.client.agent.ThinkingWords;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.NumenTheme;
import com.dwinovo.numen.api.client.ui.mc.Sprites;
import com.dwinovo.numen.api.client.ui.widget.UiRoot;
import com.dwinovo.numen.api.data.ModLanguageData;
import com.dwinovo.numen.api.mind.LibraryDesk;
import com.dwinovo.numen.api.mind.Slot;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 模型配置:自带的与自己写的在同一张表里,都能改、删;每一条可以关掉。行尾的勾 = 面板对着的那只同伴走这份档案。
 * key 不在档案里:表单上输入的 key 按厂家存进钥匙串(见 {@link ClientLibraries#saveKey})。
 *
 * <p>开了余额查询的档案,说明行后面跟着查到的余额;进页查一次,右上角刷新钮强制重查,60 秒内的结果复用。
 */
final class ProviderSection extends LibrarySection<ClientLibraries.Provider> {

    /** 进页时多久以内的结果直接复用,免得来回切页把厂家的余额接口刷爆。 */
    private static final long BALANCE_TTL_MS = 60_000;
    private static final DateTimeFormatter BALANCE_TIME = DateTimeFormatter.ofPattern("HH:mm");

    private final Map<String, ClientLibraries.Balance> balances = new HashMap<>();
    /** 每份档案的结果落地时刻,悬停里显示。 */
    private final Map<String, Long> balanceAt = new HashMap<>();
    private final Set<String> balanceChecking = new HashSet<>();
    /** 每轮刷新一个世代号:老的请求晚到也不再改状态。 */
    private long balanceGeneration;
    private long balanceAtMs;

    ProviderSection(Host host) {
        super(host);
    }

    @Override
    String title() {
        return I18n.get(ModLanguageData.Keys.PROVIDER_TITLE);
    }

    @Override
    protected void ask() {
        ClientCompanions.library().ask(LibraryDesk.PROVIDER);
    }

    @Override
    void entered() {
        super.entered();
        refreshBalances(false);
    }

    @Override
    protected LibraryListPanel<ClientLibraries.Provider> makeList() {
        return new LibraryListPanel<ClientLibraries.Provider>(
                ClientLibraries::providers,
                e -> {
                    String detail = (nb(e.provider()) ? e.provider() : "?") + " · "
                            + ThinkingWords.named(nb(e.model()) ? e.model() : "?", e.thinking())
                            + (e.hasKey() ? "" : " · " + I18n.get(ModLanguageData.Keys.PROVIDER_NO_KEY));
                    if (e.base().enabled()) {
                        String balance = balanceLine(e.id());
                        if (!balance.isEmpty()) {
                            detail += " · " + balance;
                        }
                    }
                    return new LibraryListPanel.Row(nv(e.name()), meta(e.base(), detail),
                            !e.hasKey() || (e.base().enabled() && balanceFailed(e.id())),
                            bound(Slot.PROVIDER, e.id()));
                },
                e -> Component.translatable(ModLanguageData.Keys.PROVIDER_DELETE_CONFIRM, nv(e.name())).getString(),
                e -> ClientCompanions.library().delete(LibraryDesk.PROVIDER, e.id()),
                this::edit)
                .withList(ModLanguageData.Keys.PROVIDER_ADD, ModLanguageData.Keys.PROVIDER_EMPTY, () -> open(null, new ProfileFormPanel.Draft()))
                .withMenu(e -> updateMenu(LibraryDesk.PROVIDER, e.base()))
                .withRowToggle(e -> e.base().enabled(), e -> {
                    flip(LibraryDesk.PROVIDER, e.base());
                    refreshBalances(true);
                })
                // 换绑走她的绑定(下一次请求即生效);不许解绑——同伴必须有端点
                .withBind(e -> bind(Slot.PROVIDER, e.id()), null)
                .withHeaderAction(Sprites.REFRESH, I18n.get(ModLanguageData.Keys.PROVIDER_BALANCE_REFRESH),
                        () -> refreshBalances(true))
                .following(LibraryDesk.PROVIDER);
    }

    @Override
    protected List<Component> tooltip(ClientLibraries.Provider e) {
        if (!e.base().enabled()) {
            return null;
        }
        if (balanceChecking.contains(e.id())) {
            return List.of(Component.translatable(ModLanguageData.Keys.PROVIDER_BALANCE),
                    Component.translatable(ModLanguageData.Keys.PROVIDER_BALANCE_CHECKING));
        }
        ClientLibraries.Balance balance = balances.get(e.id());
        if (balance == null) {
            return null;
        }
        BalanceResult result = balance.result();
        String error = result.error() == null ? "" : result.error();
        List<Component> lines = new ArrayList<>();
        if (BalanceResult.OK.equals(result.state())) {
            for (BalanceRow row : result.rows()) {
                String line = (row.plan() == null || row.plan().isBlank() ? "" : row.plan() + " ") + row.display();
                if (!line.isBlank()) {
                    lines.add(Component.literal(line));
                }
            }
            if (result.skipped() > 0) {
                lines.add(Component.translatable(ModLanguageData.Keys.PROVIDER_BALANCE_SKIPPED, result.skipped()));
            }
            if (lines.isEmpty()) {
                return null;
            }
        } else if (BalanceResult.AUTH.equals(result.state())) {
            lines.add(error.isBlank()
                    ? Component.translatable(ModLanguageData.Keys.PROVIDER_BALANCE_AUTH_FAILED)
                    : Component.translatable(ModLanguageData.Keys.PROVIDER_BALANCE_AUTH_ERROR, error));
        } else if (BalanceResult.FAILED.equals(result.state())) {
            lines.add(error.isBlank()
                    ? Component.translatable(ModLanguageData.Keys.PROVIDER_BALANCE_FAILED)
                    : Component.translatable(ModLanguageData.Keys.PROVIDER_BALANCE_ERROR, error));
        } else if (BalanceResult.NO_PRESET.equals(result.state())) {
            lines.add(Component.translatable(ModLanguageData.Keys.PROVIDER_BALANCE_NO_PRESET));
        } else if (BalanceResult.NEED_URL.equals(result.state())) {
            lines.add(Component.translatable(ModLanguageData.Keys.PROVIDER_BALANCE_NEED_URL_HINT));
        } else if (BalanceResult.NEED_KEY.equals(result.state())) {
            lines.add(Component.translatable(ModLanguageData.Keys.PROVIDER_BALANCE_NEED_KEY_HINT));
        } else {
            return null;
        }
        lines.add(0, Component.translatable(ModLanguageData.Keys.PROVIDER_BALANCE));
        Long at = balanceAt.get(e.id());
        if (at != null) {
            lines.add(Component.translatable(ModLanguageData.Keys.PROVIDER_BALANCE_UPDATED,
                    BALANCE_TIME.format(Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()))));
        }
        return lines;
    }

    private void edit(ClientLibraries.Provider e) {
        ProfileFormPanel.Draft draft = ProfileFormPanel.Draft.of(e.name(), e.full().profile());
        draft.apiKey = ClientLibraries.mineKey(draft.provider);
        open(e.id(), draft);
    }

    /** 列表行后面那一截:查询中 / 余额 / 各错态;没开、没识别到预设都不加字。 */
    private String balanceLine(String id) {
        if (balanceChecking.contains(id)) {
            return I18n.get(ModLanguageData.Keys.PROVIDER_BALANCE_CHECKING);
        }
        ClientLibraries.Balance balance = balances.get(id);
        if (balance == null) {
            return "";
        }
        BalanceResult result = balance.result();
        if (BalanceResult.OK.equals(result.state())) {
            String text = result.rows().stream().map(row -> row.display())
                    .filter(line -> !line.isBlank()).collect(Collectors.joining(" · "));
            if (result.skipped() > 0) {
                String more = I18n.get(ModLanguageData.Keys.PROVIDER_BALANCE_SKIPPED, result.skipped());
                text = text.isEmpty() ? more : text + " · " + more;
            }
            return text;
        }
        if (BalanceResult.AUTH.equals(result.state())) {
            return I18n.get(ModLanguageData.Keys.PROVIDER_BALANCE_AUTH_SHORT);
        }
        if (BalanceResult.FAILED.equals(result.state())) {
            return I18n.get(ModLanguageData.Keys.PROVIDER_BALANCE_FAILED);
        }
        if (BalanceResult.NO_PRESET.equals(result.state())) {
            return I18n.get(ModLanguageData.Keys.PROVIDER_BALANCE_NOT_SET);
        }
        if (BalanceResult.NEED_URL.equals(result.state())) {
            return I18n.get(ModLanguageData.Keys.PROVIDER_BALANCE_NEED_URL_SHORT);
        }
        if (BalanceResult.NEED_KEY.equals(result.state())) {
            return I18n.get(ModLanguageData.Keys.PROVIDER_BALANCE_NEED_KEY_SHORT);
        }
        return "";
    }

    private boolean balanceFailed(String id) {
        ClientLibraries.Balance balance = balances.get(id);
        return balance != null && (BalanceResult.FAILED.equals(balance.result().state())
                || BalanceResult.AUTH.equals(balance.result().state()));
    }

    /** 档案里明确打开了余额查询才问。没配置是关(手动开启),不是"按预设自动开"。 */
    private static boolean balanceEnabled(JsonObject balance) {
        return balance != null && balance.has("enabled") && balance.get("enabled").isJsonPrimitive()
                && balance.get("enabled").getAsBoolean();
    }

    /**
     * 向本机要一遍余额。{@code force} 是刷新钮;否则 60 秒内查过的直接复用。
     * 每份档案各发一次请求、各落各的结果:一家慢或不通不拖着别家的余额不显示。
     */
    private void refreshBalances(boolean force) {
        long now = System.currentTimeMillis();
        if (!force && !balances.isEmpty() && now - balanceAtMs < BALANCE_TTL_MS) {
            return;
        }
        if (!force && !balanceChecking.isEmpty()) {
            return;
        }
        List<ClientLibraries.Provider> candidates = ClientLibraries.providersInUse().stream()
                .filter(ClientLibraries.Provider::hasKey)
                .filter(p -> p.full() != null && balanceEnabled(p.full().profile().balance()))
                .toList();
        long generation = ++balanceGeneration;
        balanceChecking.clear();
        balances.clear();
        balanceAt.clear();
        if (candidates.isEmpty()) {
            balanceAtMs = now;
            return;
        }
        for (ClientLibraries.Provider p : candidates) {
            String id = p.id();
            balanceChecking.add(id);
            JsonObject body = new JsonObject();
            JsonArray ids = new JsonArray();
            ids.add(id);
            body.add("ids", ids);
            ClientCompanions.library().request(LibraryDesk.PROVIDER_BALANCE, LibraryDesk.RUN, body,
                    reply -> settleBalance(generation, id, reply));
        }
    }

    /** 一份档案的答复落地。本机桥是先落表再同线程调回调,所以这里读到的就是这一次答复那张表。 */
    private void settleBalance(long generation, String id, LibraryTables.Reply reply) {
        if (generation != balanceGeneration) {
            return;
        }
        balanceChecking.remove(id);
        balances.remove(id);
        balanceAt.remove(id);
        if (!reply.ok()) {
            balances.put(id, new ClientLibraries.Balance(id, BalanceResult.failed(reply.problem())));
            balanceAt.put(id, System.currentTimeMillis());
        } else {
            for (ClientLibraries.Balance b : ClientLibraries.balances()) {
                if (id.equals(b.id())) {
                    balances.put(id, b);
                    balanceAt.put(id, System.currentTimeMillis());
                    break;
                }
            }
        }
        if (balanceChecking.isEmpty()) {
            balanceAtMs = System.currentTimeMillis();
        }
    }

    /** 推进表单页:{@code editId} 为 {@code null} 是新建。 */
    void open(String editId, ProfileFormPanel.Draft draft) {
        ProfileFormPanel form = new ProfileFormPanel(d -> {
            JsonObject body = ProviderLibrary.profileToJson(d.toProfile());
            body.addProperty("name", d.name.trim());
            if (editId != null) {
                body.addProperty("id", editId);
            }
            ClientCompanions.library().put(LibraryDesk.PROVIDER, body);
            ClientLibraries.saveKey(d.provider, d.apiKey);
            host.pop();
            refreshBalances(true);
        }, host::pop, ClientLibraries::mineKey);
        host.push(new FormPage(host, title(), editId == null ? I18n.get(ModLanguageData.Keys.PROVIDER_ADD) : draft.name,
                new FormPage.Form() {
                    @Override public void build(int x, int y, int w, int h, UiRoot.Viewport window) {
                        form.open(draft);
                        form.setWindow(window);
                        form.build(x, y, w, h);
                    }
                    @Override public void render(IDrawSurface s, NumenTheme.Colors c, int mx, int my, long now) { form.render(s, c, mx, my, now); }
                    @Override public boolean mouseClicked(double mx, double my, int button) { return form.mouseClicked(mx, my, button); }
                    @Override public boolean mouseScrolled(double mx, double my, double amount) { return form.mouseScrolled(mx, my, amount); }
                    @Override public boolean mouseDragged(double mx, double my, double dx, double dy) { return form.mouseDragged(mx, my, dx, dy); }
                    @Override public boolean mouseReleased(double mx, double my, int button) { return form.mouseReleased(mx, my, button); }
                    @Override public boolean keyPressed(int keyCode, int modifiers) { return form.keyPressed(keyCode, modifiers); }
                    @Override public boolean charTyped(char ch) { return form.charTyped(ch); }
                    @Override public boolean hasOverlay() { return form.hasOverlay(); }
                }));
    }
}
