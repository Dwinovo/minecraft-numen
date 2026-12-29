package com.dwinovo.numen.api.library;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.agent.scope.Handle;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * 插件自带的库内容:每个插件在自己的 jar 里带一个 {@code numen/} 目录(里面是 {@code <库>/<名字>},布局和主人自己的一样),
 * 经 {@code NumenApi.bundleContent} 交上来({@link #bundle})。内容一直留在 jar 里直接读({@link #scans}),不落盘:卸了插件就没了,
 * 换了版本就是新的。哪一条加载由 {@link Library} 定。
 *
 * <p>来源可以在运行中撤回、重新登记;登记过的东西每变一次 {@link #version} 加一,读的一方据此重读。
 *
 * <p>线程:任何线程。
 */
public final class Shipped {

    /** 一个来源带来的内容。 */
    public record Bundle(String source, Path root) {}

    private static final List<Bundle> BUNDLES = new CopyOnWriteArrayList<>();
    private static volatile long version;

    private Shipped() {}

    /**
     * 登记一个来源的 {@code numen/} 目录。同一个来源重复交同一个目录是一回事,什么也不做。
     *
     * @param source 来源的名字空间(Numen 是 {@code numen},插件是它自己的 id)
     * @return 撤回这一次登记的句柄;这个来源的这个目录早就登记过(这一次什么也没做)是空
     */
    public static synchronized Optional<Handle> bundle(String source, Path root) {
        Bundle candidate = new Bundle(source, root);
        if (BUNDLES.contains(candidate)) {
            return Optional.empty();
        }
        BUNDLES.add(candidate);
        version++;
        return Optional.of(Handle.once(() -> {
            synchronized (Shipped.class) {
                if (BUNDLES.removeIf(bundle -> bundle == candidate)) {
                    version++;
                }
            }
        }));
    }

    /** 到目前为止登记的来源。 */
    public static List<Bundle> bundles() {
        return List.copyOf(BUNDLES);
    }

    /** 登记过的来源每变一次加一。 */
    public static long version() {
        return version;
    }

    /** {@code sources} 认可的那些来源在这种库里各带了什么,按登记的次序。 */
    public static List<Shelf.Scan> scans(LibraryKind kind, Predicate<String> sources) {
        List<Shelf.Scan> out = new ArrayList<>();
        for (Bundle bundle : BUNDLES) {
            if (!sources.test(bundle.source())) {
                continue;
            }
            Path dir = bundle.root().resolve(kind.dir());
            Shelf.Scan scan = Shelf.scan(kind, bundle.source(), dir);
            List<Shelf.Broken> misplaced = misplaced(kind, dir);
            // 放错位置的那层目录本身不另报一条"目录里没有该有的文件"
            List<Shelf.Broken> broken = new ArrayList<>(scan.broken().stream()
                    .filter(b -> misplaced.stream().noneMatch(m -> m.path().getParent().equals(b.path())))
                    .toList());
            broken.addAll(misplaced);
            out.add(new Shelf.Scan(scan.source(), scan.items(), broken));
        }
        return out;
    }

    /** 库目录下多套了一层目录的条目,名字写成 {@code 那层目录/文件名}。 */
    private static List<Shelf.Broken> misplaced(LibraryKind kind, Path dir) {
        List<Shelf.Broken> out = new ArrayList<>();
        for (Path folder : children(dir)) {
            if (!Files.isDirectory(folder) || kind.isDirectory() && Files.isRegularFile(folder.resolve(kind.marker()))) {
                continue;
            }
            for (Path child : children(folder)) {
                String name = child.getFileName().toString();
                if (kind.isDirectory() ? Files.isRegularFile(child.resolve(kind.marker()))
                        : Files.isRegularFile(child) && name.endsWith(kind.suffix())) {
                    out.add(new Shelf.Broken(folder.getFileName() + "/" + name, child, NotLoaded.Reason.MISPLACED));
                }
            }
        }
        return out;
    }

    private static List<Path> children(Path dir) {
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> children = Files.list(dir)) {
            return children.sorted().toList();
        } catch (IOException e) {
            Constants.LOG.warn("[numen-library] cannot scan built-in content {}: {}", dir, e.toString());
            return List.of();
        }
    }
}
