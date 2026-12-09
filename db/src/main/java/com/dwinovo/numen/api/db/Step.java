package com.dwinovo.numen.api.db;

/**
 * 迁移的一步:把某个部件的表从第 n-1 版推到第 n 版。在自己的事务里跑,连同版本号一起提交;抛异常整步回退。
 *
 * <p><b>每一步都要写成能重跑的。</b>改结构的语句(建表、建索引、加列)在有的数据库上会自己提交(H2、MySQL、MariaDB),
 * 回退带不走它:服务器正好停在"结构改了、版本号还没记上"之间,下次开库这一步会再跑一遍。所以建表、建索引带
 * {@code IF NOT EXISTS},去列用 {@link Tx#dropColumn},改结构和改数据分成不同的步。
 */
@FunctionalInterface
public interface Step {

    void apply(Tx tx);

    /** 一串 SQL 语句组成的一步(建表、加列、建索引)。 */
    static Step sql(String... statements) {
        return tx -> {
            for (String statement : statements) {
                tx.update(statement);
            }
        };
    }
}
