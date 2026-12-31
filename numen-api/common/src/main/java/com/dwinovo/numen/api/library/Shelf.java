package com.dwinovo.numen.api.library;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.home.Home;
import com.dwinovo.numen.api.store.Atomic;
import com.dwinovo.numen.api.store.Trees;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

/**
 * 一种库里主人自己的条目:{@code <库目录>/<库>/<名字>} 扫出来的那一张表。表在内存里,读不碰盘、可以在任何线程上读;
 * 写先改内存里的表(接着读马上看得到),再把落盘交给根的写车道({@link Home#io()})。手改磁盘上的文件要 {@link #reload} 才读到。
 *
 * <p>只认布局,不认条目里装的是什么;每一条把带名字的那个文件读成文字带在 {@link Item} 上——文件型的库({@link LibraryKind#files})是条目本身,
 * 目录型的({@link LibraryKind#directories})是目录里的 {@link LibraryKind#marker}。重扫时读一次,之后读名字、读正文都只读内存;
 * 目录里的其余文件用到时才读。布局与扫法和插件 jar 里自带的是同一份({@link #scan}、{@link Shipped})。哪一条加载由 {@link Library} 定。
 */
public final class Shelf {

    /**
     * 一条。
     *
     * @param path 文件型是那个文件,目录型是那个目录
     * @param text 文件型是它的正文;目录型是 {@link LibraryKind#marker} 那个文件的正文(目录里的其余文件按需读)
     */
    public record Item(EntryId id, Path path, String text) {}

    /**
     * 放在条目的位置上、却读不成条目的一样东西。
     *
     * @param path 那个目录或文件
     */
    public record Broken(String name, Path path, NotLoaded.Reason reason) {}

    /**
     * 一个来源的一种库的目录扫出来的:读成了的条目,和读不成的。
     *
     * @param source 哪个插件的;主人自己的是 {@code null}
     */
    public record Scan(String source, Map<EntryId, Item> items, List<Broken> broken) {}

    private final LibraryKind kind;
    private final Home root;
    private volatile Scan scanned = new Scan(null, Map.of(), List.of());
    private volatile long version;

    public Shelf(LibraryKind kind, Home root) {
        this.kind = kind;
        this.root = root;
        reload();
    }

    public LibraryKind kind() {
        return kind;
    }

    /** 这种库在根下的目录。 */
    public Path dir() {
        return root.file(kind.dir());
    }

    /** 读成了的全部条目。 */
    public Collection<Item> items() {
        return scanned.items().values();
    }

    /** 最近一次扫出来的(写和删当场算进去)。 */
    public Scan scanned() {
        return scanned;
    }

    public Item get(EntryId id) {
        return id == null ? null : scanned.items().get(id);
    }

    /** 主人自己的这一条的位置上有没有东西(读成没读成都算)。 */
    public boolean holds(EntryId id) {
        return get(id) != null || broken(id) != null;
    }

    private Broken broken(EntryId id) {
        return !id.isOwn() ? null
                : scanned.broken().stream().filter(b -> b.name().equals(id.name())).findFirst().orElse(null);
    }

    /** 每改一次(重扫、写、删)加一:从库的内容派生出东西的一方,据此知道要不要重新派生。 */
    public long version() {
        return version;
    }

    /** 重扫磁盘。 */
    public synchronized void reload() {
        replace(scan(kind, null, dir()));
    }

    /**
     * 一个放着这种库的目录:文件型的条目是 {@code <名字><suffix>} 文件,目录型的是里面有 {@link LibraryKind#marker} 的 {@code <名字>/} 目录。
     * 没有那个文件的目录、读不了的条目记在 {@link Scan#broken} 里;别的文件和点开头的不算。{@code dir} 可以在任何文件系统上
     * (jar 里的也是),不在是空的。
     *
     * @param source 目录里的东西是哪个插件的;主人自己的是 {@code null}
     */
    public static Scan scan(LibraryKind kind, String source, Path dir) {
        Map<EntryId, Item> items = new TreeMap<>();
        List<Broken> broken = new ArrayList<>();
        if (Files.isDirectory(dir)) {
            try (Stream<Path> children = Files.list(dir)) {
                for (Path child : children.sorted().toList()) {
                    String file = child.getFileName().toString();
                    if (kind.isDirectory()) {
                        if (Files.isDirectory(child) && EntryId.segment(file)) {
                            Path marker = child.resolve(kind.marker());
                            if (Files.isRegularFile(marker)) {
                                read(child, marker, new EntryId(source, file), items, broken);
                            } else {
                                broken.add(new Broken(file, child, NotLoaded.Reason.NO_MARKER));
                            }
                        }
                    } else if (Files.isRegularFile(child) && file.endsWith(kind.suffix())) {
                        String name = file.substring(0, file.length() - kind.suffix().length());
                        if (EntryId.segment(name)) {
                            read(child, child, new EntryId(source, name), items, broken);
                        }
                    }
                }
            } catch (IOException e) {
                Constants.LOG.warn("[numen-library] cannot scan {}: {}", dir, e.toString());
            }
        }
        return new Scan(source, items, broken);
    }

    /** 读一条:{@code path} 是条目(文件或目录),{@code text} 是带名字的那个文件。 */
    private static void read(Path path, Path text, EntryId id, Map<EntryId, Item> into, List<Broken> broken) {
        try {
            into.put(id, new Item(id, path, Files.readString(text, StandardCharsets.UTF_8)));
        } catch (IOException e) {
            Constants.LOG.warn("[numen-library] cannot read {}: {}", text, e.toString());
            broken.add(new Broken(id.name(), path, NotLoaded.Reason.UNREADABLE));
        }
    }

    /**
     * 主人自己的这一条应该在的位置(文件型是文件,目录型是目录),不管在不在。
     *
     * @throws IllegalArgumentException 这一条是插件带来的,主人的目录里没有它的位置
     */
    public Path pathOf(EntryId id) {
        if (!id.isOwn()) {
            throw new IllegalArgumentException(id + " comes with a plugin and has no place in the player's folder");
        }
        String leaf = kind.isDirectory() ? id.name() : id.name() + kind.suffix();
        return dir().resolve(leaf);
    }

    /** 新增单文件,绝不替换现有文件或链接。安装、从插件复制和表单新建走同一个入口。 */
    public synchronized void createFile(EntryId id, byte[] bytes) throws IOException {
        if (kind.isDirectory()) throw new IllegalStateException("directory entry");
        settled().join();
        Path target = pathOf(id);
        checkDirectory();
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) throw new FileAlreadyExistsException(target.toString());
        Files.createDirectories(dir());
        Path staged = Files.createTempFile(dir(), ".new-", ".tmp");
        try {
            Files.write(staged, bytes);
            Files.move(staged, target);
            reload();
            Item installed = get(id);
            if (installed == null || !java.util.Arrays.equals(bytes, installed.text().getBytes(StandardCharsets.UTF_8))) {
                if (Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)
                        && java.util.Arrays.equals(bytes, Files.readAllBytes(target))) {
                    Files.move(target, staged);
                    reload();
                }
                throw new IOException("cannot reload " + target);
            }
        } finally {
            Files.deleteIfExists(staged);
        }
    }

    public void checkDirectory() throws IOException {
        if (Files.isSymbolicLink(dir().getParent()) || Files.isSymbolicLink(dir()))
            throw new IOException("library directory is a link: " + dir());
    }

    /** 写一条文件型的条目(新建或换掉)。 */
    public synchronized Item write(EntryId id, String text) {
        if (kind.isDirectory()) {
            throw new IllegalStateException(kind.dir() + " entries are directories; use copyIn");
        }
        Path file = pathOf(id);
        Item item = new Item(id, file, text);
        put(item);
        root.io().write(() -> Atomic.write(file, text));
        return item;
    }

    /**
     * 把一个目录整个放成一条目录型的条目(新建或换掉)。{@link LibraryKind#marker} 当场读进内存,复制交给车道。
     *
     * @throws java.io.UncheckedIOException {@code source} 里的 {@link LibraryKind#marker} 读不了
     */
    public synchronized Item copyIn(EntryId id, Path source) {
        if (!kind.isDirectory()) {
            throw new IllegalStateException(kind.dir() + " entries are files; use write");
        }
        Path target = pathOf(id);
        String marker;
        try {
            marker = Files.readString(source.resolve(kind.marker()), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException("cannot read " + source.resolve(kind.marker()), e);
        }
        Item item = new Item(id, target, marker);
        put(item);
        root.io().write(() -> {
            Trees.delete(target);
            Trees.copy(source, target);
        });
        return item;
    }

    /** 删掉主人自己的这一条位置上的东西(读成没读成都删);没有是什么也不做。 */
    public synchronized void delete(EntryId id) {
        Item item = get(id);
        Broken bad = broken(id);
        if (item == null && bad == null) {
            return;
        }
        Path gone = item != null ? item.path() : bad.path();
        Map<EntryId, Item> items = new TreeMap<>(scanned.items());
        items.remove(id);
        replace(new Scan(null, items, scanned.broken().stream().filter(b -> b != bad).toList()));
        root.io().write(() -> {
            if (kind.isDirectory()) {
                Trees.delete(gone);
            } else {
                Trees.deleteFile(gone);
            }
        });
    }

    /** 到此刻为止交给车道的写都落盘之后完成(在车道的线程上)。 */
    public CompletableFuture<Void> settled() {
        CompletableFuture<Void> done = new CompletableFuture<>();
        root.io().write(() -> done.complete(null));
        return done;
    }

    private void put(Item item) {
        Map<EntryId, Item> items = new TreeMap<>(scanned.items());
        items.put(item.id(), item);
        replace(new Scan(null, items, scanned.broken().stream().filter(b -> !b.name().equals(item.id().name())).toList()));
    }

    private void replace(Scan next) {
        scanned = next;
        version++;
    }
}
