package com.dwinovo.numen.api.client.screen.settings;

import com.dwinovo.numen.api.client.agent.ClientLibraries;
import com.dwinovo.numen.api.data.ModLanguageData;
import net.minecraft.client.resources.language.I18n;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * 能在界面里改的那几种库的分区页(模型配置、声线、人设、工具扩展):点一行,主人自己的进表单({@link #edit}),插件带来的与读不通的进只读页
 * ({@link EntryPage})——前者能复制一份成自己的再改,后者只剩删除。
 */
abstract class EntrySection<T> extends LibrarySection<T> {

    private final String kind;
    private final Supplier<List<T>> entries;
    private final Function<T, ClientLibraries.Base> base;
    private final String deleteQuestion;

    /**
     * @param entries        这种库此刻的条目
     * @param base           条目里各种库共有的那几项
     * @param deleteQuestion 删之前问的那一句(语言文件的键),填进条目的名字
     */
    EntrySection(Host host, String kind, Supplier<List<T>> entries, Function<T, ClientLibraries.Base> base, String deleteQuestion) {
        super(host);
        this.kind = kind;
        this.entries = entries;
        this.base = base;
        this.deleteQuestion = deleteQuestion;
    }

    /** 只读页上写的内容。 */
    protected abstract String about(T entry);

    /** 读得通:填得进表单。 */
    protected boolean readable(T entry) {
        return true;
    }

    /** 推进改这一条的表单。 */
    protected abstract void edit(T entry);

    /** 这种库的列表,各页再往上加自己的那几样。 */
    protected final LibraryListPanel<T> listOf(Function<T, LibraryListPanel.Row> rowOf) {
        return new LibraryListPanel<>(entries, e -> base.apply(e).id(), rowOf).withOpen(this::open).following(kind);
    }

    /** 表单上"删除"做的事;新建的({@code editing} 为 {@code null})还没有可删的。 */
    protected final Runnable deletion(ClientLibraries.Base editing) {
        return editing == null ? null : () -> askDelete(kind, editing, deleteQuestion);
    }

    private void open(T entry) {
        ClientLibraries.Base b = base.apply(entry);
        if (b.own() && readable(entry)) {
            edit(entry);
        } else {
            host.push(new EntryPage(host, title(), b.name(), I18n.get(ModLanguageData.Keys.ENTRY_ABOUT), about(entry), () -> lines(b)));
        }
    }

    private List<EntryPage.Line> lines(ClientLibraries.Base b) {
        List<EntryPage.Line> out = new ArrayList<>();
        out.add(sourceLine(b));
        out.add(b.own() ? deleteLine(kind, b, deleteQuestion) : copyLine(kind, b, this::openCreated));
        return out;
    }

    private void openCreated(String id) {
        entries.get().stream().filter(e -> base.apply(e).id().equals(id)).findFirst().ifPresent(this::open);
    }
}
