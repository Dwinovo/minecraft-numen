package com.dwinovo.numen.api.agent.memory;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.IntSupplier;

/**
 * 同伴自己写的札记:她想记什么记什么——这里不替她判断什么值得记,也不替她收割任何东西。
 *
 * <p>札记存在服务端的数据库里(跟着存档走,换一台电脑登录她也还记得);大脑手里是它的<b>索引</b>:每条的名字、一句话的钩子、种类、
 * 写的那天,不带正文。坐上座位时服务端交来整份索引({@link #load}),之后她写、忘、清都先改这里的索引、再经 {@link Shelf} 在背景里发给服务端,
 * 不让她等。正文要才取({@link #read}),所以读正文是异步的。
 *
 * <h2>索引是算出来的,不另存一份</h2>
 * 进模型的只有索引({@link #formatXml}),它由各条的 {@code description} 现算,不另存一个索引:另存就是第二个真源,
 * 改了正文忘了索引,她读到的就是过时的钩子,而这种错对不上账——正文和索引都"看起来是对的"。
 *
 * <h2>为什么正文不进上下文</h2>
 * 索引一行就是一条记忆的全部钩子。短记忆(一个坐标、一句话)的 {@code description}
 * 本身就是全部事实,她看一眼就够,永远不会去 {@link #read};长记忆才值得她多花一轮
 * 展开。设计自己会降级,不需要在两种记忆之间做选择。
 *
 * <h2>不做的事</h2>
 * 没有检索、没有淘汰、没有自动抽取、没有拿世界复核。记忆是线索不是事实,过期的那条
 * 她走一趟就知道了,回执会告诉她——这是循环本来就在干的事,不必另起一套机制。
 * 条数到顶不拒绝写入,只在索引上把余量摆给她看,由她自己合并或删。
 *
 * <p>纯 JVM:不碰 Minecraft。游戏天数由持有她大脑的一方注入。
 */
public final class NoteBook {

    /** 索引上摆给她看的余量分母。到顶不拒写,只提醒——删哪条是她的事,不是我们的。 */
    public static final int SOFT_MAX = 50;

    /** 札记只有三种,索引里按它标出来。 */
    public static final List<String> TYPES = List.of("owner", "world", "lesson");

    /** 不写类型时记成哪一种:多数札记记的是看到的地方与东西。 */
    public static final String DEFAULT_TYPE = "world";

    /** 不点名的札记用的名字的前缀:{@code note-1}、{@code note-2}…… */
    private static final String UNNAMED = "note-";

    /** 一条记忆的索引:{@code description} 是索引里那一行。 */
    public record Header(String name, String description, String type, int day) {}

    /** 一条记忆:索引加上要 {@link #read} 才读得到的正文。 */
    public record Note(String name, String description, String type, int day, String content) {

        public Header header() {
            return new Header(name, description, type, day);
        }
    }

    /** 札记放在哪儿(服务端)。写是背景里的事,不等答复;正文要才取。 */
    public interface Shelf {

        /** 放进一条;同名的整条换掉。 */
        void put(Note note);

        /** 忘掉一条。 */
        void forget(String name);

        /** 全忘了。 */
        void clear();

        /** 一条的正文;没有这一条是 {@code null}。 */
        CompletableFuture<Note> get(String name);
    }

    private final Shelf shelf;
    /** 索引(按名字)。 */
    private final Map<String, Header> headers = new HashMap<>();

    /** 写一次加一;注入那侧靠它判断"变过没有",不必比对正文。 */
    private int revision;

    /** 现在是游戏第几天。 */
    private final IntSupplier today;

    /**
     * 一只同伴一本,由持有她大脑的一方造一次、一直用同一本:{@code remember} 工具和注入那侧各拿各的实例的话,工具写完只把自己那份的
     * {@link #revision} 加一,注入那侧永远看不见变化,索引就再也不重贴了。
     *
     * @param shelf 札记放在哪儿
     * @param today 现在是游戏第几天(札记盖的日子)
     */
    public NoteBook(Shelf shelf, IntSupplier today) {
        this.shelf = shelf;
        this.today = today;
    }

    // ---- 坐上座位 ----

    /** 坐上座位:索引换成服务端此刻的那一份。 */
    public synchronized void load(List<Header> served) {
        headers.clear();
        served.forEach(h -> headers.put(h.name(), h));
        revision++;
    }

    /** 旧文件里的札记交给服务端之后,把它们并进索引;索引里已经有的名字不动。 */
    public synchronized void adopt(List<Header> taken) {
        taken.forEach(h -> headers.putIfAbsent(h.name(), h));
        revision++;
    }

    // ---- 读 ----

    /** 全部记忆的索引,按天数倒序(新的在前),同天按名字——顺序稳定,注入的字节才稳定。 */
    public synchronized List<Header> index() {
        List<Header> out = new ArrayList<>(headers.values());
        out.sort(Comparator.comparingInt(Header::day).reversed().thenComparing(Header::name));
        return out;
    }

    /** 一条的索引;没有这条则 null。 */
    public synchronized Header find(String name) {
        String slug = slug(name);
        return slug.isEmpty() ? null : headers.get(slug);
    }

    /** 一条的正文,向服务端取;没有这条则完成成 null(索引里没有的不去问)。 */
    public CompletableFuture<Note> read(String name) {
        Header found = find(name);
        return found == null ? CompletableFuture.completedFuture(null) : shelf.get(found.name());
    }

    /**
     * 索引块:进模型的就这些,不含正文。空着就不发——她有没有记忆这件事由系统提示词讲,
     * 不靠一个空块去说。
     */
    public synchronized String formatXml() {
        List<Header> notes = index();
        return notes.isEmpty() ? "" : indexXml(notes, notes.size(), null);
    }

    /** 以贴进历史的上一份索引为准。变的条目按名字替换,删除只报名字,清空也要明说。 */
    public static String updateXml(List<Header> previous, List<Header> current) {
        if (previous.equals(current)) return "";
        if (previous.isEmpty() || current.isEmpty()) return indexXml(current, current.size(), null);

        Map<String, Header> remaining = new LinkedHashMap<>();
        for (Header h : previous) remaining.put(h.name(), h);
        List<Header> changed = new ArrayList<>();
        for (Header h : current) {
            if (!h.equals(remaining.remove(h.name()))) changed.add(h);
        }
        if (changed.size() == current.size()) return indexXml(current, current.size(), null);
        // 一次删很多条、或只剩几条短札记时,重贴完整索引可能更短。
        String delta = indexXml(changed, current.size(), String.join(",", remaining.keySet()));
        String full = indexXml(current, current.size(), null);
        return delta.length() < full.length() ? delta : full;
    }

    /** removed 为 null 表示全量,空串表示有增改、没有删除。 */
    private static String indexXml(List<Header> notes, int size, String removed) {
        StringBuilder sb = new StringBuilder("<memory count=\"").append(size).append('/').append(SOFT_MAX).append('"');
        if (removed != null) {
            sb.append(" delta=\"true\"");
            if (!removed.isEmpty()) sb.append(" removed=\"").append(removed).append('"');
        }
        sb.append(">\n");
        for (Header n : notes) {
            sb.append(n.name()).append(" | D").append(n.day()).append(' ').append(n.type())
                    .append(" | ").append(n.description()).append('\n');
        }
        sb.append("</memory>");
        return sb.toString();
    }

    /** 写过几次:注入那侧用它判断要不要重贴。 */
    public synchronized int revision() {
        return revision;
    }

    // ---- 写 ----

    /**
     * 写进来的类型:不写是 {@link #DEFAULT_TYPE},写了得是 {@link #TYPES} 里的一种。她的工具和主人的编辑都先过这一道,
     * 再交给 {@link #write}。
     */
    public static String typeOrDefault(String type) {
        if (type == null) {
            return DEFAULT_TYPE;
        }
        if (!TYPES.contains(type)) {
            throw new IllegalArgumentException("type is one of " + String.join(", ", TYPES) + "; got \"" + type + "\"");
        }
        return type;
    }

    /**
     * 记一条(同名覆盖)。天数由这里盖,不让她自己填——她填的是"第几天"这种相对说法时,
     * 过两周就没人知道那是哪天了。
     *
     * @param name 没点名({@code null})时用还没用过的 {@code note-N} 里最小的那个
     * @return 记下的这一条
     */
    public synchronized Note write(String name, String description, String type, String content) {
        String slug = name == null ? freeName() : slug(name);
        if (slug.isEmpty()) {
            throw new IllegalArgumentException("name must contain letters or digits");
        }
        if (description == null || description.isBlank()) {
            throw new IllegalArgumentException("description is required — it is the whole index line");
        }
        // 索引行按定义就是一行:她写成多行的话,换行会把索引弄乱。
        String line = description.strip().replaceAll("\\s*\\R\\s*", " ");
        Note note = new Note(slug, line, type, today.getAsInt(), content == null ? "" : content.strip());
        headers.put(slug, note.header());
        revision++;
        shelf.put(note);
        return note;
    }

    /** 还没用过的 {@code note-N} 里 N 最小的那个名字。 */
    private String freeName() {
        int k = 1;
        while (headers.containsKey(UNNAMED + k)) {
            k++;
        }
        return UNNAMED + k;
    }

    /** 忘掉一条;没有这条返回 false。 */
    public synchronized boolean forget(String name) {
        String slug = slug(name);
        if (slug.isEmpty() || headers.remove(slug) == null) {
            return false;
        }
        revision++;
        shelf.forget(slug);
        return true;
    }

    /** 全忘了(主人清空她的记忆)。 */
    public synchronized void clear() {
        headers.clear();
        revision++;
        shelf.clear();
    }

    /**
     * 名字 → 记忆的键:只留小写字母、数字和连字符。模型写的名字不论怎么写,同一件事得到同一个键。
     */
    private static String slug(String name) {
        if (name == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (char c : name.strip().toLowerCase(Locale.ROOT).toCharArray()) {
            if (c >= 'a' && c <= 'z' || c >= '0' && c <= '9') {
                sb.append(c);
            } else if ((c == '-' || c == '_' || c == ' ') && sb.length() > 0
                    && sb.charAt(sb.length() - 1) != '-') {
                sb.append('-');
            }
        }
        while (sb.length() > 0 && sb.charAt(sb.length() - 1) == '-') {
            sb.setLength(sb.length() - 1);
        }
        return sb.length() > 64 ? sb.substring(0, 64) : sb.toString();
    }
}
