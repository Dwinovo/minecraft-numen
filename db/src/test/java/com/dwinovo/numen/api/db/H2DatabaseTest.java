package com.dwinovo.numen.api.db;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

/** H2 上的全套用例;H2 的存储引擎自己保证主文件完整,存盘收口什么都不用做。 */
class H2DatabaseTest extends DatabaseTestBase {

    @Override
    Backend backend(Path dir) {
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
}
