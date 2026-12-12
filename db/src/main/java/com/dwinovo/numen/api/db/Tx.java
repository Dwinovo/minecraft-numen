package com.dwinovo.numen.api.db;

/**
 * 一个写事务的句柄,{@link Database#write} 给的。部件的每个写操作都把它当参数接着,自己从不开事务:
 * 跨部件的事由组装的一方开一个 {@code write},依次调几个部件的操作,要么都成要么都不成。
 */
public interface Tx extends Reads {

    /** 执行一条 INSERT/UPDATE/DELETE/DDL,返回受影响的行数。参数的绑法见 {@link Reads}。 */
    int update(String sql, Object... params);

    /**
     * 去掉一张表的一列;这张表已经没有这一列就什么都不做。迁移里去列用它:步骤要能重跑(见 {@link Step}),
     * 而"这一列还在才去掉"各家数据库没有共同的写法。
     */
    void dropColumn(String table, String column);

    /**
     * 登记一个回调:事务真的提交之后、在写车道上按登记顺序跑;回滚就不跑。内存里那份小表的副本靠它在库里确实有了这次改动之后才换掉。
     * 回调抛异常时事务已经提交,{@link Database#write} 的结果以失败收场(消息里写明已提交);其余的回调照样跑完。
     */
    void afterCommit(Runnable callback);
}
