package com.dwinovo.numen.api.db.sqlite;

import com.dwinovo.numen.api.db.Backend;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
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
 * <p>驱动(org.xerial:sqlite-jdbc)与它的原生库不在模组加载器的类路径上,而是以资源的形式放在本 jar 的
 * {@code META-INF/numen-sqlite-jdbc/} 下(构建见 db/sqlite/build.gradle),由这里一个私有的类加载器加载。
 * 原生库把 Java 类名 {@code org.sqlite.core.NativeDB} 写进了符号里,类不能改名,所以隔离靠的是加载器:
 * 别的模组也带 sqlite-jdbc 时,两份各在自己的加载器里,类、原生库、驱动注册互不可见。
 */
public final class SqliteBackend implements Backend {

    /** 驱动解开后的资源树的根(与 build.gradle 的 driverTree 一致)。 */
    private static final String ROOT = "META-INF/numen-sqlite-jdbc/";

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
        try {
            Files.createDirectories(nativeDir);
            // 驱动只认这个系统属性来决定原生库的解压目录,所以只在装原生库的这一下里设上,之后还原,不留在别人能读到的地方
            System.setProperty(TMPDIR_PROPERTY, nativeDir.toAbsolutePath().toString());
            ClassLoader loader = new TreeLoader();
            Object loaded = Class.forName("org.sqlite.core.NativeDB", true, loader).getMethod("load").invoke(null);
            if (!Boolean.TRUE.equals(loaded)) {
                throw new SQLException("The SQLite native library was not loaded from " + nativeDir);
            }
            return (Driver) Class.forName("org.sqlite.JDBC", true, loader).getDeclaredConstructor().newInstance();
        } catch (IOException | ReflectiveOperationException e) {
            throw new SQLException("Cannot load the embedded SQLite driver (native directory " + nativeDir + ")", e);
        } finally {
            if (before == null) {
                System.clearProperty(TMPDIR_PROPERTY);
            } else {
                System.setProperty(TMPDIR_PROPERTY, before);
            }
        }
    }

    /**
     * 只认资源树的类加载器:父加载器是平台加载器(看得见 java.sql,看不见模组加载器上任何别的模组带的 org.sqlite),
     * 类与资源(原生库、驱动的属性文件)都从 {@link #ROOT} 下取。
     */
    private static final class TreeLoader extends ClassLoader {

        TreeLoader() {
            super("numen-sqlite-jdbc", ClassLoader.getPlatformClassLoader());
        }

        @Override
        protected Class<?> findClass(String name) throws ClassNotFoundException {
            URL url = findResource(name.replace('.', '/') + ".classdata");
            if (url == null) {
                throw new ClassNotFoundException(name);
            }
            try (InputStream in = url.openStream()) {
                byte[] bytes = in.readAllBytes();
                return defineClass(name, bytes, 0, bytes.length);
            } catch (IOException e) {
                throw new ClassNotFoundException(name, e);
            }
        }

        @Override
        protected URL findResource(String name) {
            return SqliteBackend.class.getResource("/" + ROOT + name);
        }
    }
}
