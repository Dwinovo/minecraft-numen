package com.dwinovo.numen.api.db.sqlite;

import com.dwinovo.numen.api.db.Backend;

import org.sqlite.JDBC;
import org.sqlite.SQLiteJDBCLoader;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Driver;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Properties;

/**
 * 世界数据库的 SQLite 后端:打开一个库文件的连接,和把主文件收完整。
 *
 * <p>驱动是加载器嵌入的官方 org.xerial:sqlite-jdbc(NeoForge 的 jarJar、Fabric 的 include),原生库在它自己的 jar 里。
 * 别的模组也嵌了 sqlite-jdbc 时,加载器只留一份,原生库可能已经被那一份装好了,这时 {@code nativeDir} 用不上。
 */
public final class SqliteBackend implements Backend {

    /** 驱动自己读的系统属性:原生库解压到哪个目录。 */
    private static final String TMPDIR_PROPERTY = "org.sqlite.tmpdir";

    private static final Object LOCK = new Object();
    private static Driver driver;

    private final Path file;
    private final Path nativeDir;

    /**
     * @param file      库文件;不存在就新建,上级目录要已存在
     * @param nativeDir 原生库解压到的目录。整个 JVM 里原生库只装一次,以第一次打开时给的为准;驱动启动时会清掉这个目录里它自己上次留下的库,
     *                  所以要给本模组专用的目录,不要给共用的临时目录
     */
    public SqliteBackend(Path file, Path nativeDir) {
        this.file = file;
        this.nativeDir = nativeDir;
    }

    /** WAL 日志、同步档位 NORMAL(WAL 下进程被杀数据不坏)、忙等待五秒、外键开。 */
    @Override
    public Connection open() throws SQLException {
        Properties settings = new Properties();
        settings.setProperty("journal_mode", "WAL");
        settings.setProperty("synchronous", "NORMAL");
        settings.setProperty("busy_timeout", "5000");
        settings.setProperty("foreign_keys", "true");
        return driver(nativeDir).connect("jdbc:sqlite:" + file.toAbsolutePath(), settings);
    }

    /** 把 WAL 里的内容并回主文件并截断日志:返回后主文件自己就是完整的一份,可以直接拷走。 */
    @Override
    public void settle(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA wal_checkpoint(TRUNCATE)");
        }
    }

    private static Driver driver(Path nativeDir) throws SQLException {
        synchronized (LOCK) {
            if (driver == null) {
                driver = load(nativeDir);
            }
            return driver;
        }
    }

    private static Driver load(Path nativeDir) throws SQLException {
        String before = System.getProperty(TMPDIR_PROPERTY);
        boolean loaded;
        try {
            Files.createDirectories(nativeDir);
            // 驱动只认这个系统属性来决定原生库的解压目录,所以只在装原生库的这一下里设上,之后还原,不留在别人能读到的地方
            System.setProperty(TMPDIR_PROPERTY, nativeDir.toAbsolutePath().toString());
            loaded = SQLiteJDBCLoader.initialize();
        } catch (Exception e) {
            throw new SQLException("Cannot load the SQLite driver (native directory " + nativeDir + ")", e);
        } finally {
            if (before == null) {
                System.clearProperty(TMPDIR_PROPERTY);
            } else {
                System.setProperty(TMPDIR_PROPERTY, before);
            }
        }
        if (!loaded) {
            throw new SQLException("The SQLite native library was not loaded from " + nativeDir);
        }
        return new JDBC();
    }
}
