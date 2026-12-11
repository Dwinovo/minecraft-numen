package com.dwinovo.numen.api.db;

import java.sql.Connection;
import java.sql.SQLException;

/**
 * 一个具体的数据库:怎么连上、怎么把磁盘上的主文件收完整。{@code db} 本身不带任何驱动,驱动模块各自实现这个接口
 * (SQLite、H2、外部的 MySQL 等);{@link Database} 只经它拿连接。
 *
 * <p>线程:{@link Database} 只在自己的写车道上调用这里的方法,实现不需要自己同步。
 */
public interface Backend {

    /** 打开这个库的唯一一条连接;{@link Database} 随后把它切成手动提交,并在关库时关掉它。 */
    Connection open() throws SQLException;

    /**
     * 让磁盘上的主文件完整(例如 SQLite 把预写日志并回主文件),使"先存盘再拷文件"拿到的是完整的一份;服务器型数据库什么都不用做。
     * 调用时连接上没有未提交的写。
     */
    void settle(Connection connection) throws SQLException;
}
