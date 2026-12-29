package com.dwinovo.numen.api.client.screen.settings;

import com.dwinovo.numen.api.agent.llm.ProviderLibrary;
import com.dwinovo.numen.api.client.agent.ClientCompanions;
import com.dwinovo.numen.api.client.agent.ClientLibraries;
import com.dwinovo.numen.api.client.agent.EntryWords;
import com.dwinovo.numen.api.client.agent.ThinkingWords;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.NumenTheme;
import com.dwinovo.numen.api.client.ui.widget.UiRoot;
import com.dwinovo.numen.api.data.ModLanguageData;
import com.dwinovo.numen.api.mind.LibraryDesk;
import com.dwinovo.numen.api.mind.Slot;
import com.google.gson.JsonObject;
import net.minecraft.client.resources.language.I18n;

/**
 * 模型配置:每一条可以关掉。行尾的勾 = 面板对着的那只同伴走这份档案;给她换在她的编辑页。
 * key 不在档案里:表单上输入的 key 按厂家存进钥匙串(见 {@link ClientLibraries#saveKey})。
 */
final class ProviderSection extends EntrySection<ClientLibraries.Provider> {

    ProviderSection(Host host) {
        super(host, LibraryDesk.PROVIDER, ClientLibraries::providers, ClientLibraries.Provider::base, ModLanguageData.Keys.PROVIDER_DELETE_CONFIRM);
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
        return listOf(e -> new LibraryListPanel.Row(nv(e.name()), EntryWords.meta(e.base(), about(e)), !e.hasKey(), bound(Slot.PROVIDER, e.id())))
                .withList(ModLanguageData.Keys.PROVIDER_ADD, ModLanguageData.Keys.PROVIDER_EMPTY, () -> form(null, new ProfileFormPanel.Draft()))
                .withRowToggle(e -> e.base().enabled(), e -> flip(LibraryDesk.PROVIDER, e.base()));
    }

    @Override
    protected String about(ClientLibraries.Provider e) {
        return (nb(e.provider()) ? e.provider() : "?") + " · " + ThinkingWords.named(nb(e.model()) ? e.model() : "?", e.thinking())
                + (e.hasKey() ? "" : " · " + I18n.get(ModLanguageData.Keys.PROVIDER_NO_KEY));
    }

    @Override
    protected boolean readable(ClientLibraries.Provider e) {
        return e.full() != null;
    }

    @Override
    protected void edit(ClientLibraries.Provider e) {
        ProfileFormPanel.Draft draft = ProfileFormPanel.Draft.of(e.name(), e.full().profile());
        draft.apiKey = ClientLibraries.mineKey(draft.provider);
        form(e.base(), draft);
    }

    /** 推进表单页:{@code editing} 为 {@code null} 是新建。 */
    private void form(ClientLibraries.Base editing, ProfileFormPanel.Draft draft) {
        ProfileFormPanel form = new ProfileFormPanel(d -> {
            JsonObject body = ProviderLibrary.profileToJson(d.toProfile());
            body.addProperty("name", d.name.trim());
            if (editing != null) {
                body.addProperty("id", editing.id());
            }
            ClientCompanions.library().put(LibraryDesk.PROVIDER, body);
            ClientLibraries.saveKey(d.provider, d.apiKey);
            host.pop();
        }, host::pop, deletion(editing), ClientLibraries::mineKey, host::tip);
        host.push(new FormPage(host, title(), editing == null ? I18n.get(ModLanguageData.Keys.PROVIDER_ADD) : editing.name(),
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
