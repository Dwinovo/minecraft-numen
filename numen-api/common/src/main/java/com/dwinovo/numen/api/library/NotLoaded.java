package com.dwinovo.numen.api.library;

/**
 * 库里一条放在那儿、却没有加载的东西,和原因。只在 {@link Library} 一处算出来。
 *
 * @param name   它的文件名(技能是目录名);插件放错位置的带着多套的那层目录
 * @param source 哪个插件带的;主人自己的是 {@code null}
 * @param winner 重名时已经加载了的那一条的全名({@link EntryId#qualify});别的原因是 {@code null}
 * @param path   它在哪:主人自己的是盘上的位置,插件带的是它在 jar 里的位置
 */
public record NotLoaded(String name, String source, Reason reason, String winner, String path) {

    public enum Reason {
        /** 和同一个来源里加载了的另一条重名。 */
        DUPLICATE,
        /** 目录里没有那个必须有的文件。 */
        NO_MARKER,
        /** 没写名字。 */
        NO_NAME,
        /** 没写说明。 */
        NO_DESCRIPTION,
        /** 读不了。 */
        UNREADABLE,
        /** 插件多套了一层目录。 */
        MISPLACED
    }
}
