package com.dwinovo.numen.api.client.screen.settings;

import com.dwinovo.numen.api.agent.balance.BalanceResult;
import com.dwinovo.numen.api.agent.llm.ProviderLibrary;
import com.dwinovo.numen.api.client.agent.ClientCompanions;
import com.dwinovo.numen.api.client.agent.ClientLibraries;
import com.dwinovo.numen.api.client.agent.LatestReply;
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

    private final Map<String, ClientLibraries.Balance> balances = new HashMap<>();
    private final Set<String> balanceChecking = new HashSet<>();
    private final LatestReply balanceReply = new LatestReply();
    private boolean balanceRefreshing;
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
                    String balance = balanceLine(e.id());
                    if (!balance.isEmpty()) {
                        detail += " · " + balance;
                    }
                    return new LibraryListPanel.Row(nv(e.name()), meta(e.base(), detail),
                            !e.hasKey() || balanceFailed(e.id()), bound(Slot.PROVIDER, e.id()));
                },
                e -> Component.translatable(ModLanguageData.Keys.PROVIDER_DELETE_CONFIRM, nv(e.name())).getString(),
                e -> ClientCompanions.library().delete(LibraryDesk.PROVIDER, e.id()),
                this::edit)
                .withList(ModLanguageData.Keys.PROVIDER_ADD, ModLanguageData.Keys.PROVIDER_EMPTY, () -> open(null, new ProfileFormPanel.Draft()))
                .withMenu(e -> updateMenu(LibraryDesk.PROVIDER, e.base()))
                .withRowToggle(e -> e.base().enabled(), e -> flip(LibraryDesk.PROVIDER, e.base()))
                // 换绑走她的绑定(下一次请求即生效);不许解绑——同伴必须有端点
                .withBind(e -> bind(Slot.PROVIDER, e.id()), null)
                .withHeaderAction(Sprites.REFRESH, I18n.get(ModLanguageData.Keys.PROVIDER_BALANCE_REFRESH),
                        () -> refreshBalances(true))
                .following(LibraryDesk.PROVIDER);
    }

    @Override
    protected List<Component> tooltip(ClientLibraries.Provider e) {
        if (balanceChecking.contains(e.id())) {
            return List.of(Component.translatable(ModLanguageData.Keys.PROVIDER_BALANCE_CHECKING));
        }
        ClientLibraries.Balance balance = balances.get(e.id());
        if (balance == null) {
            return null;
        }
        BalanceResult result = balance.result();
        if (BalanceResult.OK.equals(result.state())) {
            if (result.rows().isEmpty()) {
                return null;
            }
            return result.rows().stream()
                    .map(row -> (row.plan() == null || row.plan().isBlank() ? "" : row.plan() + " ") + row.display())
                    .filter(line -> !line.isBlank())
                    .map(line -> (Component) Component.literal(line))
                    .toList();
        }
        if (BalanceResult.FAILED.equals(result.state()) || BalanceResult.AUTH.equals(result.state())) {
            return List.of(Component.translatable(ModLanguageData.Keys.PROVIDER_BALANCE_ERROR,
                    result.error() == null ? "" : result.error()));
        }
        return null;
    }

    private void edit(ClientLibraries.Provider e) {
        ProfileFormPanel.Draft draft = ProfileFormPanel.Draft.of(e.name(), e.full().profile());
        draft.apiKey = ClientLibraries.mineKey(draft.provider);
        open(e.id(), draft);
    }

    /** 列表行后面那一截:查询中 / 余额 / 失败;没开、没识别到预设都不加字。 */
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
            return result.rows().stream().map(row -> row.display())
                    .filter(text -> !text.isBlank()).collect(Collectors.joining(" · "));
        }
        if (BalanceResult.FAILED.equals(result.state()) || BalanceResult.AUTH.equals(result.state())) {
            return I18n.get(ModLanguageData.Keys.PROVIDER_BALANCE_FAILED);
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
     * 有 key 的档案都问一遍——没开启/没预设的由本机当场答 off/no_preset,不发网络请求。
     */
    private void refreshBalances(boolean force) {
        long now = System.currentTimeMillis();
        if (!force && !balances.isEmpty() && now - balanceAtMs < BALANCE_TTL_MS) {
            return;
        }
        if (balanceRefreshing && !force) {
            return;
        }
        List<ClientLibraries.Provider> candidates = ClientLibraries.providersInUse().stream()
                .filter(ClientLibraries.Provider::hasKey)
                .filter(p -> p.full() != null && balanceEnabled(p.full().profile().balance()))
                .toList();
        balanceChecking.clear();
        for (ClientLibraries.Provider p : candidates) {
            balanceChecking.add(p.id());
        }
        if (candidates.isEmpty()) {
            balances.clear();
            balanceAtMs = now;
            return;
        }
        JsonObject body = new JsonObject();
        JsonArray ids = new JsonArray();
        candidates.forEach(p -> ids.add(p.id()));
        body.add("ids", ids);
        balanceRefreshing = true;
        ClientCompanions.library().request(LibraryDesk.PROVIDER_BALANCE, LibraryDesk.RUN, body,
                balanceReply.take(reply -> {
                    balanceRefreshing = false;
                    balanceChecking.clear();
                    balances.clear();
                    if (!reply.ok()) {
                        for (ClientLibraries.Provider p : candidates) {
                            balances.put(p.id(), new ClientLibraries.Balance(p.id(),
                                    BalanceResult.failed(reply.problem())));
                        }
                    } else {
                        for (ClientLibraries.Balance b : ClientLibraries.balances()) {
                            balances.put(b.id(), b);
                        }
                    }
                    balanceAtMs = System.currentTimeMillis();
                }));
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
