package com.dwinovo.numen.api.client.screen.settings;

import com.dwinovo.numen.api.client.ClientMachines;
import com.dwinovo.numen.api.client.agent.ClientCompanions;
import com.dwinovo.numen.api.client.agent.ClientLibraries;
import com.dwinovo.numen.api.client.data.ClientPrefs;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.NumenTheme;
import com.dwinovo.numen.api.client.ui.widget.UiRoot;
import com.dwinovo.numen.api.data.ModLanguageData;
import com.dwinovo.numen.api.mind.LibraryDesk;
import com.dwinovo.numen.api.mind.Slot;
import com.dwinovo.numen.api.voice.VoiceProfile;
import com.google.gson.JsonObject;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;

import java.util.UUID;

/**
 * 声线:这台电脑上的一种库,她用哪条记在她的绑定里。条目里没有 key——key 按服务存在这台电脑的钥匙串里,没填的那行标红提醒。
 * 列表第一行的总开关是这台电脑自己的设置。行尾的勾 = 面板对着的那只同伴正在用的声线。
 */
final class VoiceSection extends LibrarySection<ClientLibraries.Voice> {

    VoiceSection(Host host) {
        super(host);
    }

    @Override
    String title() {
        return I18n.get(ModLanguageData.Keys.VOICE_TITLE);
    }

    @Override
    protected void ask() {
        ClientCompanions.library().ask(LibraryDesk.VOICE);
    }

    @Override
    protected LibraryListPanel<ClientLibraries.Voice> makeList() {
        return new LibraryListPanel<ClientLibraries.Voice>(
                ClientLibraries::voices,
                e -> {
                    var voice = e.profile();
                    if (voice == null) {
                        return new LibraryListPanel.Row(e.name(), meta(e.base(), "?"), true, null);
                    }
                    String detail;
                    if (VoiceProfile.BACKEND_SOVITS.equals(voice.backend())) detail = nb(voice.refAudio()) ? voice.refAudio() : "?";
                    else if (VoiceProfile.BACKEND_MINIMAX.equals(voice.backend())
                            || VoiceProfile.BACKEND_FISH.equals(voice.backend())) detail = nb(voice.voice()) ? voice.voice() : "?";
                    else detail = nb(voice.model()) ? voice.model() : "?";
                    String line = I18n.get(ModLanguageData.Keys.VOICE_LIST_META, voice.backend(), detail,
                            Math.round(voice.volume() * 5.0f));
                    boolean noKey = !VoiceProfile.BACKEND_SOVITS.equals(voice.backend())
                            && ClientMachines.get().keychain().get(voice.keyService()) == null;
                    if (noKey) line += " · " + I18n.get(ModLanguageData.Keys.VOICE_NO_KEY, voice.keyService());
                    return new LibraryListPanel.Row(e.name(), meta(e.base(), line), noKey, bound(Slot.VOICE, e.id()));
                },
                e -> Component.translatable(ModLanguageData.Keys.VOICE_DELETE_CONFIRM, nv(e.name())).getString(),
                e -> ClientCompanions.library().delete(LibraryDesk.VOICE, e.id()),
                this::edit)
                .withList(ModLanguageData.Keys.VOICE_ADD, ModLanguageData.Keys.VOICE_EMPTY, () -> open(null, VoiceFormPanel.freshDraft()))
                .withMenu(e -> updateMenu(LibraryDesk.VOICE, e.base()))
                .withRowToggle(e -> e.base().enabled(), e -> flip(LibraryDesk.VOICE, e.base()))
                // 换绑、解绑走她的绑定,下一句话就用新声线
                .withBind(e -> bind(Slot.VOICE, e.id()), e -> bind(Slot.VOICE, null))
                .withToggle(ModLanguageData.Keys.VOICE_ENABLED, ClientPrefs::voiceEnabled, ClientPrefs::setVoiceEnabled)
                .following(LibraryDesk.VOICE);
    }

    private void edit(ClientLibraries.Voice e) {
        var voice = e.profile();
        if (voice == null) {
            return;   // 读不通的条目没有可改的
        }
        var d = new VoiceFormPanel.Draft();
        d.backend = voice.backend();
        d.name = nv(e.name());
        d.service = voice.service();
        d.url = voice.url();
        d.apiKey = nv(ClientMachines.get().keychain().get(voice.keyService()));
        d.groupId = voice.groupId();
        d.model = voice.model();
        d.voice = voice.voice();
        d.refAudio = voice.refAudio();
        d.promptText = voice.promptText();
        d.textLang = voice.textLang();
        // 存的是增益(0.2~2.0),表单显示 1~10 档
        d.volume = Math.round(Math.clamp(voice.volume(), 0.2f, 2.0f) * 5.0f);
        open(e.id(), d);
    }

    /** 推进表单页:{@code editId} 为 {@code null} 是新建。 */
    private void open(String editId, VoiceFormPanel.Draft draft) {
        VoiceFormPanel form = new VoiceFormPanel(d -> {
            save(editId, d);
            host.pop();
        }, host::pop);
        host.push(new FormPage(host, title(), editId == null ? I18n.get(ModLanguageData.Keys.VOICE_ADD) : draft.name,
                new FormPage.Form() {
                    @Override public void build(int x, int y, int w, int h, UiRoot.Viewport window) {
                        form.open(draft);
                        form.build(x, y, w, h, window);
                    }
                    @Override public void render(IDrawSurface s, NumenTheme.Colors c, int mx, int my, long now) { form.render(s, c, mx, my, now); }
                    @Override public boolean mouseClicked(double mx, double my, int button) { return form.mouseClicked(mx, my, button); }
                    @Override public boolean mouseScrolled(double mx, double my, double amount) { return form.mouseScrolled(mx, my, amount); }
                    @Override public boolean mouseDragged(double mx, double my, double dx, double dy) { return form.mouseDragged(mx, my, dx, dy); }
                    @Override public boolean mouseReleased(double mx, double my, int button) { return form.mouseReleased(mx, my, button); }
                    @Override public boolean keyPressed(int keyCode, int modifiers) { return form.keyPressed(keyCode, modifiers); }
                    @Override public boolean charTyped(char ch) { return form.charTyped(ch); }
                    @Override public boolean hasOverlay() { return form.hasOverlay(); }
                    @Override public void closed() { form.cancelPendingTest(); }   // 离开表单:在途的试听回调作废
                }));
    }

    /**
     * 存一条声线:服务商、音色、参数交给库(不含 key),表单上的 key 存进这台电脑的钥匙串——合成在这台电脑上,key 不离开它。
     * 对着一只同伴新建声线 = 给她配音:新条目的 id 随答复回来,直接绑给发请求时的那只同伴。
     */
    private void save(String editId, VoiceFormPanel.Draft d) {
        JsonObject body = VoiceFormPanel.profileOf(d).toJson();
        body.addProperty("name", d.name.trim());
        if (editId != null) {
            body.addProperty("id", editId);
        }
        UUID companion = host.uuid();
        if (editId == null && companion != null) {
            ClientCompanions.library().put(LibraryDesk.VOICE, body, reply -> {
                if (reply.created() != null) {
                    ClientCompanions.getOrCreate(companion).bind(Slot.VOICE, reply.created());
                }
            });
        } else {
            ClientCompanions.library().put(LibraryDesk.VOICE, body);
        }
        String service = VoiceFormPanel.profileOf(d).keyService();
        String typed = d.apiKey.strip();
        if (!typed.equals(nv(ClientMachines.get().keychain().get(service)))) {
            ClientMachines.get().keychain().put(service, typed);
        }
    }
}
