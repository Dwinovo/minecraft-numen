package com.dwinovo.numen.api.db;

import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/**
 * 只能读的句柄:{@link Database#read} 给的就是它,类型上就写不进去。SQL 用位置参数 {@code ?},参数按 Java 类型绑:
 * {@code String}、{@code long}/{@code int}、{@code boolean}(存成 1/0)、{@code byte[]}、{@code null};别的类型是编程错误。
 *
 * <p>失败(SQL 错、绑不上)抛 {@link com.dwinovo.numen.api.store.StoreException},消息里带那条 SQL。
 */
public interface Reads {

    /** 查出所有行,每行经 {@code mapper} 变成一个对象(不许返回 null)。 */
    <T> List<T> query(String sql, Function<Rows, T> mapper, Object... params);

    /** 至多一行的查询:没有行给空,一行给它;多于一行是调用方对这张表的假设错了,抛异常。 */
    <T> Optional<T> queryOne(String sql, Function<Rows, T> mapper, Object... params);
}
