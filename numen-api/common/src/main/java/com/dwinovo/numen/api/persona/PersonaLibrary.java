package com.dwinovo.numen.api.persona;

import com.dwinovo.numen.api.library.EntryId;
import com.dwinovo.numen.api.library.Library;
import com.dwinovo.numen.api.library.LibraryKind;
import com.dwinovo.numen.api.library.NotLoaded;

import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/** 一个人设是一份 Markdown。文件名决定身份,全文就是给模型的提示词。 */
public final class PersonaLibrary {

    private static final String SUFFIX = ".md";
    public static final int MAX_FILE_NAME_BYTES = 200;
    public static final int MAX_BYTES = 32 * 1024;
    private static final String SPACE = "\\p{IsWhite_Space}\\uFEFF";
    private static final Pattern EDGE_SPACE = Pattern.compile("^[" + SPACE + "]|[" + SPACE + "]\\z");
    private static final Pattern CONTENT = Pattern.compile("[^" + SPACE + "]");
    public static final LibraryKind KIND = new LibraryKind("persona", SUFFIX, null, (id, text) ->
            new LibraryKind.Called(id.name(), validName(id.name()) && validText(text) ? null : NotLoaded.Reason.UNREADABLE));

    /** 只剥最后一个扩展名。不可原样安装的名字没有对应的本地条目。 */
    public static EntryId fileId(String fileName) {
        if (fileName == null || !fileName.endsWith(SUFFIX)) return null;
        String name = fileName.substring(0, fileName.length() - SUFFIX.length());
        return validName(name) ? EntryId.own(name) : null;
    }

    public static boolean validName(String name) {
        return EntryId.portable(name) && fits(name + SUFFIX, MAX_FILE_NAME_BYTES)
                && !EDGE_SPACE.matcher(name).find();
    }

    public static boolean validText(String text) {
        return text != null && fits(text, MAX_BYTES) && text.indexOf('\0') < 0
                && CONTENT.matcher(text).find();
    }

    private static boolean fits(String value, int bytes) {
        return value.length() <= bytes && StandardCharsets.UTF_8.newEncoder().canEncode(value)
                && value.getBytes(StandardCharsets.UTF_8).length <= bytes;
    }

    public record Persona(String id, String name, String text) {}

    private final Library library;

    public PersonaLibrary(Library library) {
        this.library = library;
    }

    /** 这个 id 的、此刻在用的人设。 */
    public Persona get(String id) {
        Library.Entry entry = library.find(EntryId.parse(id));
        return entry == null ? null : new Persona(entry.id().toString(), entry.name(), entry.text());
    }
}
