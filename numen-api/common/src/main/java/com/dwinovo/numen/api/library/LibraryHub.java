package com.dwinovo.numen.api.library;

import com.dwinovo.numen.api.home.Home;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/**
 * 主人电脑上她的大脑要用的各种库的出处:每种库只有一份 {@link Library}——插件自带的({@link Shipped},直接从 jar 里读)加主人自己
 * 的({@link Shelf},{@code <库目录>/<库>/<名字>})。各库的消费方(人设、模型档案、声线、技能、MCP 工具)拿同一种库的同一份,读写的是
 * 同一个对象。
 *
 * <p>线程:任何线程取;写走货架的车道。
 */
public final class LibraryHub {

    private final Home home;
    private final Switches switches;
    private final Predicate<String> sources;
    private final Map<String, Library> libraries = new ConcurrentHashMap<>();

    private LibraryHub(Home home, Switches switches, Predicate<String> sources) {
        this.home = home;
        this.switches = switches;
        this.sources = sources;
    }

    /**
     * @param home     主人的库目录
     * @param switches 主人对各条的开关记在哪
     * @param sources  哪些来源带的内容算数
     */
    public static LibraryHub local(Home home, Switches switches, Predicate<String> sources) {
        return new LibraryHub(home, switches, sources);
    }

    /** 这种库。 */
    public Library library(LibraryKind kind) {
        return libraries.computeIfAbsent(kind.dir(), dir -> new Library(new Shelf(kind, home), sources, switches));
    }

    /** 把已经开过的库都重扫一遍:手改磁盘上的文件在这里读到。 */
    public void reloadAll() {
        libraries.values().forEach(Library::reload);
    }
}
