package com.dwinovo.numen.api.db;

import com.dwinovo.numen.api.db.sqlite.SqliteBackend;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

/**
 * 测试用的两个引擎:同一份用例在每个引擎上各跑一遍。"测试怎么在一个目录里开 SQLite / H2"只在这里定义一次,
 * 各模块的测试经 java-test-fixtures 拿到它:SQLite 是发出去的那个后端,H2 只在测试里。
 */
public enum Engine {

    /** 生产的那一个后端(嵌在发行 jar 里的 SQLite),各模块的测试跑的就是发出去的东西。 */
    SQLITE {
        @Override
        public Backend backend(Path dir) {
            return new SqliteBackend(dir.resolve("test.db"), NATIVE_DIR);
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

    /**
     * SQLite 的原生库解压在各模块自己的构建目录里,整个测试 JVM 共用这一个:装进来的原生库在进程退出前一直被占着(Windows 上删不掉),
     * 所以不能放在会被逐个测试清理的临时目录里;放构建目录而不放系统临时目录,是因为驱动启动时会清掉目录里它自己留下的库,
     * 不能让它碰到别人的。
     */
    private static final Path NATIVE_DIR = Path.of("build", "sqlite-native").toAbsolutePath();

    /** 这个引擎在 {@code dir} 里的库;同一个目录再调一次得到同一个库文件(重开用)。 */
    public abstract Backend backend(Path dir);
}
