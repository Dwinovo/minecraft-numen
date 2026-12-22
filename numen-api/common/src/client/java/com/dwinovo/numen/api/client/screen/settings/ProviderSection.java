package com.dwinovo.numen.api.client.screen.settings;

import com.dwinovo.numen.api.agent.llm.ProviderLibrary;
import com.dwinovo.numen.api.client.agent.ClientCompanions;
import com.dwinovo.numen.api.client.agent.ClientLibraries;
import com.dwinovo.numen.api.client.agent.ThinkingWords;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.NumenTheme;
import com.dwinovo.numen.api.client.ui.widget.UiRoot;
import com.dwinovo.numen.api.data.ModLanguageData;
import com.dwinovo.numen.api.mind.LibraryDesk;
import com.dwinovo.numen.api.mind.Slot;
import com.google.gson.JsonObject;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;

/**
 * 模型配置:自带的与自己写的在同一张表里,都能改、删;每一条可以关掉。行尾的勾 = 面板对着的那只同伴走这份档案。
 * key 不在档案里:表单上输入的 key 按厂家存进钥匙串(见 {@link ClientLibraries#saveKey})。
 */
final class ProviderSection extends LibrarySection<ClientLibraries.Provider> {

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
    protected LibraryListPanel<ClientLibraries.Provider> makeList() {
        return new LibraryListPanel<ClientLibraries.Provider>(
                ClientLibraries::providers,
                e -> {
                    String detail = (nb(e.provider()) ? e.provider() : "?") + " · "
                            + ThinkingWords.named(nb(e.model()) ? e.model() : "?", e.thinking())
                            + (e.hasKey() ? "" : " · " + I18n.get(ModLanguageData.Keys.PROVIDER_NO_KEY));
                    return new LibraryListPanel.Row(nv(e.name()), meta(e.base(), detail), !e.hasKey(), bound(Slot.PROVIDER, e.id()));
                },
                e -> Component.translatable(ModLanguageData.Keys.PROVIDER_DELETE_CONFIRM, nv(e.name())).getString(),
                e -> ClientCompanions.library().delete(LibraryDesk.PROVIDER, e.id()),
                this::edit)
                .withList(ModLanguageData.Keys.PROVIDER_ADD, ModLanguageData.Keys.PROVIDER_EMPTY, () -> open(null, new ProfileFormPanel.Draft()))
                .withMenu(e -> updateMenu(LibraryDesk.PROVIDER, e.base()))
                .withRowToggle(e -> e.base().enabled(), e -> flip(LibraryDesk.PROVIDER, e.base()))
                // 换绑走她的绑定(下一次请求即生效);不许解绑——同伴必须有端点
                .withBind(e -> bind(Slot.PROVIDER, e.id()), null)
                .following(LibraryDesk.PROVIDER);
    }

    private void edit(ClientLibraries.Provider e) {
        ProfileFormPanel.Draft draft = ProfileFormPanel.Draft.of(e.name(), e.full().profile());
        draft.apiKey = ClientLibraries.mineKey(draft.provider);
        open(e.id(), draft);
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
        }, host::pop, ClientLibraries::mineKey, host::tip);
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
