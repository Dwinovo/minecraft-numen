package com.dwinovo.numen.api.library;

import com.dwinovo.numen.api.Constants;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;

/**
 * 主人这台电脑上的一种库:主人自己文件夹里的({@link Shelf})和各插件 jar 里自带的({@link Shipped})列在一张表里。一条的身份带着来源
 * ({@link EntryId}),两边互不相干:同一个名字两边都有就是两条。写和删只动主人自己的;自带的只读,想改先复制一份成自己的
 * ({@link #copy})。想关掉的条目用开关({@link Switches},记在他的偏好里)。
 *
 * <p>哪一条加载只在这里定。读不成、缺了该有的东西的不加载({@link LibraryKind#check});全名({@link EntryId#qualify})已经被占了的也不
 * 加载——全名带着来源,所以重名只出在同一个来源里。没加载的都带着原因({@link #notLoaded}),新出现的各在日志里记一条。
 *
 * <p>线程:读任何线程;写在大脑的线程(落盘走货架根的车道,见 {@link Shelf})。
 */
public final class Library {

    /** 想改、想删一条插件带来的:办不成的原因。 */
    public static final String READ_ONLY = "that entry comes with a plugin; copy it to your own to change it";

    /**
     * 一条加载了的。
     *
     * @param name    给人看的名字({@link EntryName})
     * @param enabled 主人没把它关掉
     */
    public record Entry(EntryId id, String name, Shelf.Item item, boolean enabled) {

        /** 冠上来源的名字:在整个库里只有它叫这个。 */
        public String fullName() {
            return id.qualify(name);
        }

        /** 文件型是它的正文,目录型是 {@link LibraryKind#marker} 的正文;都在内存里。 */
        public String text() {
            return item.text();
        }

        /** 文件型是那个文件,目录型是那个目录;自带条目的在它来源的 jar 里。 */
        public Path path() {
            return item.path();
        }
    }

    /** 合出来的表,和合它时两边各自的版本。 */
    private record Table(long own, long jar, Map<EntryId, Shelf.Item> loaded, List<NotLoaded> notLoaded) {}

    private final LibraryKind kind;
    private final Shelf shelf;
    private final Predicate<String> sources;
    private final Switches switches;
    private volatile Table table;

    /**
     * @param shelf   主人自己的
     * @param sources 哪些来源带的内容算数
     */
    public Library(Shelf shelf, Predicate<String> sources, Switches switches) {
        this.kind = shelf.kind();
        this.shelf = shelf;
        this.sources = sources;
        this.switches = switches;
    }

    public LibraryKind kind() {
        return kind;
    }

    /** 主人自己的条目的存放处。 */
    public Shelf shelf() {
        return shelf;
    }

    /** 两边任一边改过就变大;开关不算,它们不动内容。 */
    public long version() {
        return shelf.version() + Shipped.version();
    }

    /** 重扫主人自己的目录。 */
    public void reload() {
        shelf.reload();
    }

    private Table table() {
        long own = shelf.version();
        long jar = Shipped.version();
        Table read = table;
        if (read == null || read.own() != own || read.jar() != jar) {
            List<NotLoaded> known = read == null ? List.of() : read.notLoaded();
            read = merge(own, jar);
            table = read;
            read.notLoaded().stream().filter(missed -> !known.contains(missed)).forEach(this::warn);
        }
        return read;
    }

    private void warn(NotLoaded missed) {
        Constants.LOG.warn("[numen-library] {} from {} is not loaded: {}", missed.path(),
                missed.source() == null ? "the player's folder" : missed.source(),
                switch (missed.reason()) {
                    case DUPLICATE -> "same name as " + missed.winner();
                    case NO_MARKER -> "the folder has no " + kind.marker();
                    case NO_NAME -> "it has no name";
                    case NO_DESCRIPTION -> "it has no description";
                    case UNREADABLE -> "it cannot be read";
                    case MISPLACED -> "entries go directly under numen/" + kind.dir() + "/";
                });
    }

    private Table merge(long ownVersion, long jarVersion) {
        List<Shelf.Scan> scans = new ArrayList<>();
        scans.add(shelf.scanned());
        scans.addAll(Shipped.scans(kind, sources));
        Map<EntryId, Shelf.Item> loaded = new TreeMap<>();
        List<NotLoaded> notLoaded = new ArrayList<>();
        Set<String> taken = new HashSet<>();
        for (Shelf.Scan scan : scans) {
            scan.broken().forEach(b -> notLoaded.add(new NotLoaded(b.name(), scan.source(), b.reason(), null,
                    b.path().toString())));
            for (Shelf.Item item : scan.items().values()) {
                EntryId id = item.id();
                LibraryKind.Called as = kind.check().of(id, item.text());
                String full = id.qualify(as.name());
                NotLoaded.Reason problem = as.problem() != null ? as.problem()
                        : taken.contains(full) || loaded.containsKey(id) ? NotLoaded.Reason.DUPLICATE : null;
                if (problem == null) {
                    loaded.put(id, item);
                    taken.add(full);
                } else {
                    notLoaded.add(new NotLoaded(id.name(), id.source(), problem,
                            problem == NotLoaded.Reason.DUPLICATE ? full : null, item.path().toString()));
                }
            }
        }
        return new Table(ownVersion, jarVersion, loaded, List.copyOf(notLoaded));
    }

    /** 加载了的全部,主人自己的在前,含被关掉的(带着 {@link Entry#enabled})。 */
    public List<Entry> entries() {
        return table().loaded().values().stream().map(this::entry).toList();
    }

    /** 放在那儿却没有加载的,各带原因。 */
    public List<NotLoaded> notLoaded() {
        return table().notLoaded();
    }

    /** 此刻在用的:没被关掉的。消费方(提示词、程序、模型调用)读的是它。 */
    public List<Entry> active() {
        return entries().stream().filter(Entry::enabled).toList();
    }

    /** 此刻在用的这一条;没有或被关掉是 {@code null}。 */
    public Entry find(EntryId id) {
        Entry entry = findAny(id);
        return entry != null && entry.enabled() ? entry : null;
    }

    /** 这一条,不管开关;没有是 {@code null}。 */
    public Entry findAny(EntryId id) {
        Shelf.Item item = id == null ? null : table().loaded().get(id);
        return item == null ? null : entry(item);
    }

    /** 给主人新建的一条起的 id:{@code base} 他已经用了就追加 _2/_3…。 */
    public EntryId unique(String base) {
        EntryId candidate = EntryId.own(base);
        for (int i = 2; shelf.holds(candidate); i++) {
            candidate = EntryId.own(base + "_" + i);
        }
        return candidate;
    }

    /**
     * 写一条主人自己的文件型条目。
     *
     * @throws IllegalArgumentException 这一条是插件带来的
     */
    public void write(EntryId id, String text) {
        shelf.write(id, text);
    }

    /**
     * 把一条自带的原样复制成主人自己的({@link EntryId#own} 同一个文件名),之后那一份归他改;自带的那条还在。
     *
     * @return 办不成的原因;办成是 {@code null}
     */
    public String copy(EntryId id) {
        Shelf.Item bundled = id.isOwn() ? null : table().loaded().get(id);
        if (bundled == null) {
            return "no plugin brings that entry";
        }
        EntryId own = EntryId.own(id.name());
        if (shelf.holds(own)) {
            return "you already have an entry of your own with that name";
        }
        if (kind.isDirectory()) {
            shelf.copyIn(own, bundled.path());
        } else {
            try {
                shelf.createFile(own, bundled.text().getBytes(StandardCharsets.UTF_8));
            } catch (IOException e) {
                Constants.LOG.warn("[numen-library] cannot copy {}: {}", id, e.toString());
                return "cannot create the local file";
            }
        }
        return null;
    }

    /**
     * 删掉主人自己的这一条(没加载的也删得掉)。
     *
     * @return 办不成的原因;办成是 {@code null}
     */
    public String delete(EntryId id) {
        if (!id.isOwn()) {
            return READ_ONLY;
        }
        if (!shelf.holds(id)) {
            return "no such entry";
        }
        shelf.delete(id);
        return null;
    }

    public boolean enabled(EntryId id) {
        return switches.enabled(kind.dir(), id);
    }

    public void setEnabled(EntryId id, boolean enabled) {
        switches.set(kind.dir(), id, enabled);
    }

    private Entry entry(Shelf.Item item) {
        return new Entry(item.id(), EntryName.of(kind, item), item, enabled(item.id()));
    }
}
