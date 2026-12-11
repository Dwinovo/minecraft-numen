package com.dwinovo.numen.api.client.screen.settings;

import com.dwinovo.numen.api.client.agent.ClientCompanions;
import com.dwinovo.numen.api.client.agent.ClientLibraries;
import com.dwinovo.numen.api.client.screen.PopupMenu;
import com.dwinovo.numen.api.client.ui.NumenTheme;
import com.dwinovo.numen.api.client.ui.frame.Frame;
import com.dwinovo.numen.api.client.ui.mc.Sprites;
import com.dwinovo.numen.api.data.ModLanguageData;
import com.dwinovo.numen.api.mind.LibraryDesk;
import com.dwinovo.numen.api.mind.Slot;
import com.dwinovo.numen.api.owner.Libraries;
import com.google.gson.JsonObject;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 条目库的分区页(模型配置、声线、人设、工具扩展、技能、插件):一张 {@link LibraryListPanel},每次选到这个分区重搭一张、
 * 向库要一遍最新的表。各库只说自己的列表怎么搭({@link #makeList})、进页时向库要什么({@link #ask})、悬停一行说什么({@link #tooltip})。
 *
 * <p>内容库共有的几样也在这里:说明行里的标记、自带内容的新版处理、开关、"面板对着的那只同伴绑的是不是这一条"。
 */
abstract class LibrarySection<T> extends SectionPage {

    private LibraryListPanel<T> list;

    LibrarySection(Host host) {
        super(host);
    }

    /** 搭这个库的列表(每次进页一张新的:表要最新的)。 */
    protected abstract LibraryListPanel<T> makeList();

    /** 进页时向库要最新的表。 */
    protected abstract void ask();

    /** 悬停在一行的行体上说什么;不说是 {@code null}。 */
    protected List<Component> tooltip(T entry) {
        return null;
    }

    @Override
    void entered() {
        list = makeList();
        ask();
    }

    private LibraryListPanel<T> list() {
        if (list == null) list = makeList();
        return list;
    }

    @Override
    LibraryListPanel.HeaderAction headerAction() {
        return list().headerAction();
    }

    @Override
    protected void build() {
        list().build(bodyX(), contentTop(), bodyW(), contentH(), x, y, w, h);
    }

    @Override
    protected void drawContent(Frame f, NumenTheme.Colors c, int mouseX, int mouseY) {
        list().render(f.surface(), c, mouseX, mouseY, clock());
        T hovered = list().entryAtBody(mouseX, mouseY);
        List<Component> tip = hovered == null ? null : tooltip(hovered);
        if (tip != null) host.tip(tip, mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        return built() && list().mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double amount) {
        return built() && list().mouseScrolled(mx, my, amount);
    }

    @Override
    public boolean keyPressed(int keyCode, int modifiers) {
        return built() && list().keyPressed(keyCode, modifiers);   // Esc 收菜单、关删除确认
    }

    // ---- 内容库共有的几样 ----

    /** 说明行:关着、自带、改过、有新版、来源卸载了,这些标记在前,各库自己的说明在后。 */
    static String meta(ClientLibraries.Base b, String detail) {
        List<String> tags = new ArrayList<>();
        if (!b.enabled()) tags.add(I18n.get(ModLanguageData.Keys.LIBRARY_OFF));
        if (b.shipped()) tags.add(I18n.get(ModLanguageData.Keys.LIBRARY_SHIPPED));
        if (b.modified()) tags.add(I18n.get(ModLanguageData.Keys.LIBRARY_MODIFIED));
        if (b.update()) tags.add(I18n.get(ModLanguageData.Keys.LIBRARY_UPDATE));
        if (b.gone()) tags.add(I18n.get(ModLanguageData.Keys.LIBRARY_GONE));
        return tags.isEmpty() ? detail : String.join(" · ", tags) + " · " + detail;
    }

    static void request(String kind, String op, ClientLibraries.Base b) {
        JsonObject body = new JsonObject();
        body.addProperty("id", b.id());
        ClientCompanions.library().request(kind, op, body);
    }

    /** 主人自己的开关:关掉的条目他的同伴看不到(开关记在他自己的偏好里)。 */
    static void flip(String kind, ClientLibraries.Base b) {
        request(kind, b.enabled() ? Libraries.DISABLE : Libraries.ENABLE, b);
    }

    /**
     * jar 自带条目的右键菜单:jar 又带来新版时,采用新版或保留自己的(这一版不再提示);改过的,可以"恢复默认"——丢掉
     * 自己的改动、取回 jar 里的这一版。
     */
    static List<PopupMenu.Item> updateMenu(String kind, ClientLibraries.Base b) {
        List<PopupMenu.Item> items = new ArrayList<>();
        if (b.update()) {
            items.add(new PopupMenu.Item(Sprites.CHECK, I18n.get(ModLanguageData.Keys.LIBRARY_ACCEPT), false,
                    () -> request(kind, LibraryDesk.ACCEPT, b)));
            items.add(new PopupMenu.Item(Sprites.EDIT, I18n.get(ModLanguageData.Keys.LIBRARY_DISMISS), false,
                    () -> request(kind, LibraryDesk.DISMISS, b)));
        }
        if (b.modified() && !b.gone()) {
            items.add(new PopupMenu.Item(Sprites.CHECK, I18n.get(ModLanguageData.Keys.LIBRARY_RESTORE), false,
                    () -> request(kind, LibraryDesk.RESTORE, b)));
        }
        return items;
    }

    /** 面板对着的那只同伴这一项绑的是不是这一条:库列表行尾的勾按它画。面板没对着哪一只是 {@code null}(这一列不画)。 */
    protected final Boolean bound(Slot slot, String entryId) {
        return host.uuid() == null ? null : ClientCompanions.getOrCreate(host.uuid()).binds(slot, entryId);
    }

    /** 把这一条绑给面板对着的那只同伴({@code entryId} 为 {@code null} = 不绑);没对着哪一只就不动。 */
    protected final void bind(Slot slot, String entryId) {
        if (host.uuid() != null) {
            ClientCompanions.getOrCreate(host.uuid()).bind(slot, entryId);
        }
    }

    static boolean nb(String s) {
        return s != null && !s.isBlank();
    }

    static String nv(String s) {
        return s == null ? "" : s;
    }
}
