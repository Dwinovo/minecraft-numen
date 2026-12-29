package com.dwinovo.numen.api.client.screen.settings;

import com.dwinovo.numen.api.client.agent.ClientCompanions;
import com.dwinovo.numen.api.client.agent.ClientLibraries;
import com.dwinovo.numen.api.client.agent.EntryWords;
import com.dwinovo.numen.api.client.ui.NumenTheme;
import com.dwinovo.numen.api.client.ui.frame.Frame;
import com.dwinovo.numen.api.data.ModLanguageData;
import com.dwinovo.numen.api.mind.LibraryDesk;
import com.dwinovo.numen.api.mind.Slot;
import com.dwinovo.numen.api.owner.Libraries;
import com.google.gson.JsonObject;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.function.Consumer;

/**
 * 条目库的分区页(模型配置、声线、人设、工具扩展、技能、插件):一张 {@link LibraryListPanel},每次选到这个分区重搭一张、
 * 向库要一遍最新的表。各库只说自己的列表怎么搭({@link #makeList})、进页时向库要什么({@link #ask})、悬停一行说什么({@link #tooltip})。
 *
 * <p>内容库共有的几样也在这里:复制与删除、开关、"面板对着的那只同伴绑的是不是这一条"。
 */
abstract class LibrarySection<T> extends SectionPage {

    private LibraryListPanel<T> list;
    /** 列表此刻在最上面(没有推进来的页盖着)。 */
    private boolean showing;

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
        ClientCompanions.library().ask(Libraries.PLUGIN);   // 来源的写法要插件的名字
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
        list().build(bodyX(), contentTop(), bodyW(), contentH());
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
    public void shown() {
        showing = true;
    }

    @Override
    public void hidden() {
        showing = false;
    }

    // ---- 内容库共有的几样:条目页上的行 ----

    /** 从哪来。 */
    static EntryPage.Line sourceLine(ClientLibraries.Base b) {
        return EntryPage.Line.fact("source", I18n.get(ModLanguageData.Keys.ENTRY_SOURCE), EntryWords.source(b.source()));
    }

    /**
     * 把插件带来的这一条复制成主人自己的:回到列表,复制好了把新的那一条的 id 交给 {@code open} 打开(没办成的原因列表自己画)。
     * 他已经有一条同文件名的,这一行只写明,点不动。
     */
    protected final EntryPage.Line copyLine(String kind, ClientLibraries.Base shipped, Consumer<String> open) {
        String label = I18n.get(ModLanguageData.Keys.ENTRY_COPY);
        if (ClientLibraries.copied(kind, shipped)) {
            return EntryPage.Line.fact("copy", label, I18n.get(ModLanguageData.Keys.ENTRY_COPIED));
        }
        return EntryPage.Line.action("copy", label, () -> {
            host.pop();
            JsonObject body = new JsonObject();
            body.addProperty("id", shipped.id());
            ClientCompanions.library().request(kind, LibraryDesk.COPY, body, reply -> {
                if (reply.ok() && showing) open.accept(reply.created());
            });
        });
    }

    /** 删掉主人自己的这一条;{@code question} 见 {@link #askDelete}。 */
    protected final EntryPage.Line deleteLine(String kind, ClientLibraries.Base own, String question) {
        return EntryPage.Line.danger("delete", I18n.get("numen.dismiss.delete"), () -> askDelete(kind, own, question));
    }

    /** 问一句({@code question} 是语言文件的键,填进条目的名字),点了删除才删;删完回到列表,在那儿留一句回执。 */
    protected final void askDelete(String kind, ClientLibraries.Base own, String question) {
        host.confirm(I18n.get(question, own.name()), I18n.get("numen.dismiss.delete"), () -> {
            ClientCompanions.library().delete(kind, own.id());
            host.pop();
            list().noticeSuccess(I18n.get("numen.gui.list.deleted", own.name()));
        });
    }

    // ---- 内容库共有的几样:开关与绑定 ----

    static void request(String kind, String op, ClientLibraries.Base b) {
        JsonObject body = new JsonObject();
        body.addProperty("id", b.id());
        ClientCompanions.library().request(kind, op, body);
    }

    /** 主人自己的开关:关掉的条目他的同伴看不到(开关记在他自己的偏好里)。 */
    static void flip(String kind, ClientLibraries.Base b) {
        request(kind, b.enabled() ? Libraries.DISABLE : Libraries.ENABLE, b);
    }

    /** 面板对着的那只同伴这一项绑的是不是这一条:库列表行尾的勾按它画。面板没对着哪一只是 {@code null}(这一列不画)。 */
    protected final Boolean bound(Slot slot, String entryId) {
        return host.uuid() == null ? null : ClientCompanions.getOrCreate(host.uuid()).binds(slot, entryId);
    }

    static boolean nb(String s) {
        return s != null && !s.isBlank();
    }

    static String nv(String s) {
        return s == null ? "" : s;
    }
}
