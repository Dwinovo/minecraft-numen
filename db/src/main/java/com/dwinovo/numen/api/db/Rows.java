package com.dwinovo.numen.api.db;

/**
 * 查询结果里当前这一行的只读视图,按列名取值;只在映射函数运行期间有效,不要带出去。不做反射映射:
 * 每个部件自己写一行怎么变成它的对象。
 *
 * <p>取值失败(没有这一列、类型不对)抛 {@link com.dwinovo.numen.api.store.StoreException}。
 */
public interface Rows {

    /** 这一列是不是 SQL 的 NULL。 */
    boolean isNull(String column);

    /** 文本;NULL 给 {@code null}。 */
    String getString(String column);

    /** 整数;NULL 抛异常(先用 {@link #isNull} 问),不悄悄当成 0。 */
    long getLong(String column);

    /** 同 {@link #getLong},超出 int 的值抛异常。 */
    int getInt(String column);

    /** 存成整数的布尔:非 0 为真;NULL 抛异常。 */
    boolean getBoolean(String column);

    /** 字节串;NULL 给 {@code null}。 */
    byte[] getBytes(String column);
}
