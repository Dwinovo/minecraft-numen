package com.dwinovo.numen.api.library;

import java.util.Comparator;
import java.util.regex.Pattern;

/**
 * 库里一条的身份:谁带来的,加上它的文件名(目录型的库是目录名)。写出来主人自己的就是名字({@code fishing}),插件带来的前面写着插件
 * ({@code tlm:maid-keeping})。名字里不能有冒号({@link #segment}),所以两种写法分得开,主人的与插件的、各插件之间永远不会是同一个。
 * 她的绑定、偏好里的开关、界面与库协议记的都是它。改文件名时要一起迁移引用。
 *
 * @param source 带来它的插件的 id;主人自己的是 {@code null}
 * @param name   文件名
 */
public record EntryId(String source, String name) implements Comparable<EntryId> {

    private static final Pattern DEVICE = Pattern.compile("(?i)(?:con|prn|aux|nul|(?:com|lpt)[1-9¹²³]) *(?:\\.|\\z)");

    /** 可跨平台落盘的路径段。Windows 在第一个点前识别设备名。 */
    public static boolean portable(String name) {
        return segment(name) && !name.endsWith(".") && !DEVICE.matcher(name).lookingAt();
    }

    /** 主人自己的在前,再按来源、按名字。 */
    private static final Comparator<EntryId> ORDER = Comparator
            .comparing(EntryId::source, Comparator.nullsFirst(Comparator.naturalOrder())).thenComparing(EntryId::name);

    public EntryId {
        if (source != null && !segment(source) || !segment(name)) {
            throw new IllegalArgumentException("a source or an entry name must not be empty or contain path characters: "
                    + source + ", " + name);
        }
    }

    /** 主人自己的一条。 */
    public static EntryId own(String name) {
        return new EntryId(null, name);
    }

    /** 读 {@link #toString} 写出来的;写法不对是 {@code null}。 */
    public static EntryId parse(String text) {
        if (text == null) {
            return null;
        }
        int colon = text.indexOf(':');
        String source = colon < 0 ? null : text.substring(0, colon);
        String name = text.substring(colon + 1);
        return (source == null || segment(source)) && segment(name) ? new EntryId(source, name) : null;
    }

    /** 是主人自己的,不是插件带来的。 */
    public boolean isOwn() {
        return source == null;
    }

    /** 给这一条的一个称呼({@link LibraryKind.Called}、给人看的名字)冠上它的来源:插件带来的是 {@code 插件:称呼},主人自己的原样。 */
    public String qualify(String called) {
        return source == null ? called : source + ":" + called;
    }

    /** 能不能当目录名或文件名的一段:不空、不以点开头、不含路径与 Windows 文件名的非法字符。 */
    public static boolean segment(String text) {
        if (text == null || text.isBlank() || text.startsWith(".") || !text.equals(text.strip())) {
            return false;
        }
        for (int i = 0; i < text.length(); i++) {
            if ("\\/:*?\"<>|".indexOf(text.charAt(i)) >= 0 || Character.isISOControl(text.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    /** 把玩家随手写的名字清成能当一段用的:去掉非法字符与首尾空白、开头的点;清完是空的用 {@code fallback}。 */
    public static String clean(String raw, String fallback) {
        String s = raw == null ? "" : raw.strip().replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "");
        while (s.startsWith(".")) {
            s = s.substring(1).strip();
        }
        return s.isEmpty() ? fallback : s;
    }

    @Override
    public int compareTo(EntryId other) {
        return ORDER.compare(this, other);
    }

    @Override
    public String toString() {
        return qualify(name);
    }
}
