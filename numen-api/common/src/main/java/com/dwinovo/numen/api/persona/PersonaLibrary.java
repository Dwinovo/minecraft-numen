package com.dwinovo.numen.api.persona;

import com.dwinovo.numen.api.library.EntryId;
import com.dwinovo.numen.api.library.FrontMatter;
import com.dwinovo.numen.api.library.Library;
import com.dwinovo.numen.api.library.LibraryKind;

import java.util.List;

/**
 * 主人的人设库:库的一种({@link #KIND}),<b>一个 .md 文件就是一个人设</b>——{@code persona/<命名空间>/<名字>.md}。
 * 开头可以有一段和 {@code SKILL.md} 同一种写法的元信息,{@code name:} 是给人看的名字({@link com.dwinovo.numen.api.library.EntryName});
 * 其余是正文,想写啥写啥,原样注入 {@code <persona>},零结构约束,界面列表用正文截断做预览。随 Numen 与插件发布的
 * 与主人自己写的在同一个货架里,存储、开关、同步都是 {@link Library} 这一套;写在库协议那一处({@code LibraryDesk})。
 * 这里只声明条目长什么样,并给消费方一个按人设 id 取正文的口。
 *
 * <p>人设的 id 是 {@code 命名空间:文件名}({@link EntryId}),建出来就不变,同伴的绑定记的是它。
 */
public final class PersonaLibrary {

    /** 人设这种库:一条一个 {@code .md}。 */
    public static final LibraryKind KIND = LibraryKind.files("persona", ".md");

    /** 一个人设。{@code id} 是 {@code 命名空间:文件名},{@code name} 是给人看的名字,{@code text} 是正文(不含元信息)。 */
    public record Persona(String id, String name, String text) {}

    private final Library library;

    public PersonaLibrary(Library library) {
        this.library = library;
    }

    /** 重扫目录——外部编辑器的修改在这里读到。 */
    public void reload() {
        library.reload();
    }

    /** 此刻在用的人设(没关掉的、有正文的)。 */
    public List<Persona> list() {
        return library.active().stream().map(PersonaLibrary::persona).filter(p -> !p.text().isEmpty()).toList();
    }

    /** 叫这个 id、此刻在用的人设;没有、被关掉或没有正文是 {@code null}。 */
    public Persona get(String id) {
        Library.Entry entry = library.find(EntryId.parse(id));
        return entry == null || persona(entry).text().isEmpty() ? null : persona(entry);
    }

    /** 删人设文件。绑定跟着同伴走,这里不管;在用的同伴回落兜底快照,不会失忆。 */
    public void remove(String id) {
        EntryId entry = EntryId.parse(id);
        if (entry != null) {
            library.shelf().delete(entry);
        }
    }

    private static Persona persona(Library.Entry entry) {
        return new Persona(entry.id().toString(), entry.name(), FrontMatter.parse(entry.text()).content().strip());
    }
}
