package com.dwinovo.numen.api.db;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * 测试用的两个引擎:同一份用例在每个引擎上各跑一遍。"测试怎么在一个目录里开 SQLite / H2"只在这里定义一次,
 * 各模块的测试经 java-test-fixtures 拿到它(连同两个驱动,生产的 db 不带驱动)。
 */
public enum Engine {

    /** 就是 0012 里"默认 SQLite"那一份的样子:预写日志、开外键,存盘时把日志并回主文件。 */
    SQLITE {
        @Override
        public Backend backend(Path dir) {
            return new Backend() {
                @Override
                public Connection open() throws SQLException {
                    Connection connection = DriverManager.getConnection("jdbc:sqlite:" + dir.resolve("test.db"));
                    try (Statement statement = connection.createStatement()) {
                        statement.execute("PRAGMA journal_mode = WAL");
                        statement.execute("PRAGMA foreign_keys = ON");
                    }
                    return connection;
                }

                @Override
                public void settle(Connection connection) throws SQLException {
                    try (Statement statement = connection.createStatement()) {
                        statement.execute("PRAGMA wal_checkpoint(TRUNCATE)");
                    }
                }
            };
        }
    },

    /** H2 的存储引擎自己保证主文件完整,存盘收口什么都不用做。 */
    H2 {
        @Override
        public Backend backend(Path dir) {
            return new Backend() {
                @Override
                public Connection open() throws SQLException {
                    return DriverManager.getConnection("jdbc:h2:file:" + dir.resolve("test"));
                }

                @Override
                public void settle(Connection connection) {
                }
            };
        }
    };

    /** 这个引擎在 {@code dir} 里的库;同一个目录再调一次得到同一个库文件(重开用)。 */
    public abstract Backend backend(Path dir);
}
