package com.dwinovo.numen.api.db;

/**
 * 迁移的一步:把某个部件的表从第 n-1 版推到第 n 版。在自己的事务里跑,连同版本号一起提交;抛异常整步回退。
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
