package com.dwinovo.numen.api.client.screen.settings;

import com.dwinovo.numen.api.client.agent.ClientCompanions;
import com.dwinovo.numen.api.client.agent.ClientLibraries;
import com.dwinovo.numen.api.client.agent.EntryWords;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.NumenTheme;
import com.dwinovo.numen.api.client.ui.mc.Sprites;
import com.dwinovo.numen.api.client.ui.widget.UiRoot;
import com.dwinovo.numen.api.data.ModLanguageData;
import com.dwinovo.numen.api.mind.LibraryDesk;
import com.dwinovo.numen.api.mind.Slot;
import com.google.gson.JsonObject;
import net.minecraft.client.resources.language.I18n;

/**
 * 人设:库目录里的 .md 文件。进页先重扫(外部编辑器的修改即时可见),页头右端的 ↻ 也是重扫。
 * 行尾的勾 = 面板对着的那只同伴的人设;给她换人设在她的编辑页。
 */
final class PersonaSection extends EntrySection<ClientLibraries.Persona> {

    PersonaSection(Host host) {
        super(host, LibraryDesk.PERSONA, ClientLibraries::personas, ClientLibraries.Persona::base, "numen.persona.delete_confirm");
    }

    @Override
    String title() {
        return I18n.get("numen.settings.nav.persona");
    }

    @Override
    protected void ask() {
        rescan();
    }

    private static void rescan() {
        ClientCompanions.library().request(LibraryDesk.PERSONA, LibraryDesk.RELOAD, new JsonObject());
    }

    @Override
    protected LibraryListPanel<ClientLibraries.Persona> makeList() {
        // 正文预览压成单行(MD 里的换行在一行里没有意义)
        return listOf(p -> new LibraryListPanel.Row(p.name(), EntryWords.meta(p.base(), p.oneLine()), false, bound(Slot.PERSONA, p.id())))
                .withList("numen.persona.add", "numen.persona.empty", () -> form(null, new PersonaFormPanel.Draft()))
                .withRowToggle(p -> p.base().enabled(), p -> flip(LibraryDesk.PERSONA, p.base()))
                .withHeaderAction(Sprites.REFRESH, I18n.get(ModLanguageData.Keys.LIBRARY_RELOAD), PersonaSection::rescan);
    }

    @Override
    protected String about(ClientLibraries.Persona p) {
        return p.text();
    }

    @Override
    protected void edit(ClientLibraries.Persona p) {
        PersonaFormPanel.Draft d = new PersonaFormPanel.Draft();
        d.name = p.name();
        d.text = p.text();
        form(p.base(), d);
    }

    /** 推进表单页:{@code editing} 为 {@code null} 是新建;编辑时保留打开时的正文,避免覆盖外部修改。 */
    private void form(ClientLibraries.Base editing, PersonaFormPanel.Draft draft) {
        String original = draft.text;
        PersonaFormPanel form = new PersonaFormPanel((d, error) -> {
            JsonObject body = new JsonObject();
            if (editing != null) {
                body.addProperty("id", editing.id());
                body.addProperty("original", original);
            }
            body.addProperty("name", d.name);
            body.addProperty("text", d.text);
            ClientCompanions.library().put(LibraryDesk.PERSONA, body, reply -> {
                if (reply.ok()) host.pop();
                else error.accept(I18n.get(LibraryDesk.NAME_IN_USE.equals(reply.problem())
                        ? ModLanguageData.Keys.LIBRARY_CONFLICT : ModLanguageData.Keys.LIBRARY_DISK));
            });
        }, host::pop, deletion(editing));
        host.push(new FormPage(host, title(), editing == null ? I18n.get("numen.persona.add") : editing.name(),
                new FormPage.Form() {
                    @Override public void build(int x, int y, int w, int h, UiRoot.Viewport window) {
                        form.open(draft);
                        form.build(x, y, w, h);
                    }
                    @Override public void render(IDrawSurface s, NumenTheme.Colors c, int mx, int my, long now) { form.render(s, c, mx, my, now); }
                    @Override public boolean mouseClicked(double mx, double my, int button) { return form.mouseClicked(mx, my, button); }
                    @Override public boolean mouseScrolled(double mx, double my, double amount) { return form.mouseScrolled(mx, my, amount); }
                    @Override public boolean mouseDragged(double mx, double my, double dx, double dy) { return form.mouseDragged(mx, my, dx, dy); }
                    @Override public boolean mouseReleased(double mx, double my, int button) { return form.mouseReleased(mx, my, button); }
                    @Override public boolean keyPressed(int keyCode, int modifiers) { return form.keyPressed(keyCode, modifiers); }
                    @Override public boolean charTyped(char ch) { return form.charTyped(ch); }
                }));
    }
}
