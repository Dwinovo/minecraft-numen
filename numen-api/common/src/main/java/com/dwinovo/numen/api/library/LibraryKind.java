package com.dwinovo.numen.api.library;

/**
 * 一种库只声明"一条长什么样":放在哪个目录,一条是一个文件还是一个目录,叫什么名字、缺了什么就用不了。存储、开关、自带的与自己的、
 * 重名时谁加载都是 {@link Library} 这一套,与库里装的是什么无关。
 *
 * <p>布局统一是 {@code <根>/<库>/<名字>}:根是各 jar 里的 {@code numen/}({@link Shipped})和主人电脑上的库目录({@link LibraryHub})。
 *
 * @param dir    库的目录名,如 {@code persona}
 * @param suffix 文件型的库:一条是 {@code <名字><suffix>} 一个文件;目录型的库为 {@code null}
 * @param marker 目录型的库:一条是 {@code <名字>/} 一个目录,里面必须有这个文件(如 {@code SKILL.md});文件型的库为 {@code null}
 * @param check  一条叫什么、能不能用
 */
public record LibraryKind(String dir, String suffix, String marker, Check check) {

    /** 读一条的正文({@link Shelf.Item#text}),说它叫什么、能不能用。 */
    @FunctionalInterface
    public interface Check {
        Called of(EntryId id, String text);
    }

    /**
     * @param name    使用方拿什么称呼这一条,不带来源({@link EntryId#qualify});一个来源里叫同一个名字的只加载一条
     * @param problem 用不了的原因;能用是 {@code null}
     */
    public record Called(String name, NotLoaded.Reason problem) {}

    /** 按文件名称呼,正文写成什么样都算数。 */
    private static final Check BY_FILE_NAME = (id, text) -> new Called(id.name(), null);

    /** 一条一个文件:{@code <库>/<名字><suffix>}。 */
    public static LibraryKind files(String dir, String suffix) {
        return new LibraryKind(dir, suffix, null, BY_FILE_NAME);
    }

    /** 一条一个目录:{@code <库>/<名字>/<marker>} 加目录里的其余文件。 */
    public static LibraryKind directories(String dir, String marker) {
        return directories(dir, marker, BY_FILE_NAME);
    }

    /** 同上,称呼与可用与否由 {@code check} 读 {@code marker} 定。 */
    public static LibraryKind directories(String dir, String marker, Check check) {
        return new LibraryKind(dir, null, marker, check);
    }

    /** 一条是不是一个目录。 */
    public boolean isDirectory() {
        return marker != null;
    }
}
