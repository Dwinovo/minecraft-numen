package com.dwinovo.numen.api.db.sqlite;

import com.dwinovo.numen.api.db.Backend;

import org.sqlite.JDBC;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Driver;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Properties;

/**
 * 世界数据库的 SQLite 后端:打开一个库文件的连接,和把主文件收完整。
 *
 * <p>驱动是加载器嵌入的 org.xerial:sqlite-jdbc(:db:sqlite-jdbc 打的那个 jar;NeoForge 的 jarJar、Fabric 的 include);别的模组也嵌了时,加载器只留一份。
 *
 * <p>第一次连接时驱动把本机的原生库解压到 JVM 的临时目录({@code java.io.tmpdir})再装进来。这个目录由启动游戏的一方决定,
 * 它知道这台设备上哪里允许装原生库:手机启动器指到应用内部目录,游戏目录所在的外部存储不允许;临时目录禁止执行的服务器由服主用启动参数另指。
 */
public final class SqliteBackend implements Backend {

    private static final Driver DRIVER = new JDBC();

    private final Path file;

    /** @param file 库文件;不存在就新建,上级目录要已存在 */
    public SqliteBackend(Path file) {
        this.file = file;
    }

    /** WAL 日志、同步档位 NORMAL(WAL 下进程被杀数据不坏)、忙等待五秒、外键开。 */
    @Override
    public Connection open() throws SQLException {
        Properties settings = new Properties();
        settings.setProperty("journal_mode", "WAL");
        settings.setProperty("synchronous", "NORMAL");
        settings.setProperty("busy_timeout", "5000");
        settings.setProperty("foreign_keys", "true");
        return DRIVER.connect("jdbc:sqlite:" + file.toAbsolutePath(), settings);
    }

    /** 把 WAL 里的内容并回主文件并截断日志:返回后主文件自己就是完整的一份,可以直接拷走。 */
    @Override
    public void settle(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA wal_checkpoint(TRUNCATE)");
        }
    }
}
