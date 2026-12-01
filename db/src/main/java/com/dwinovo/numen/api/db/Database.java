package com.dwinovo.numen.api.db;

import com.dwinovo.numen.api.store.SerialExecutor;
import com.dwinovo.numen.api.store.StoreException;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * 一个数据库:一个后端、一条连接、一条串行的车道。所有 SQL 都在这条车道上跑,从不在调用方的线程上,所以主线程提交了就走,
 * 结果从 future 里拿;写和读排在同一条队里,读到的永远包含它之前提交的每一次写。
 *
 * <p>本类不认识任何业务,唯一属于它的表是版本表 {@code numen_schema}(部件名、跑到第几步);其余的表归各个部件,
 * 经 {@link Schema} 的迁移步骤建出来。
 *
 * <p>线程:任何线程调;连接只在车道上碰。
 */
public final class Database {

    /** 版本表:每个部件一行,记它已经跑完的最后一步的编号。 */
    private static final String VERSION_TABLE = "numen_schema";

    private final Backend backend;
    private final SerialExecutor lane;
    /** 只在车道上读写;关库后为 null。 */
    private Connection connection;

    private Database(Backend backend, Executor executor) {
        this.backend = backend;
        this.lane = new SerialExecutor(executor);
    }

    /**
     * 打开库并把各部件的迁移跑完(都在车道上)。任何一步失败,库不算打开:future 以 {@link StoreException} 失败,连接已关。
     * 库里记的版本比代码认识的高(数据是更新的版本写的)也拒绝打开。名册里没有的部件在版本表里留着不动。
     *
     * @param executor 车道借用的执行器;车道自己把任务串成一个接一个,不占线程
     * @throws IllegalArgumentException 部件名重复:这是编程错误,不等到车道上才报
     */
    public static CompletableFuture<Database> open(Backend backend, List<Schema> schemas, Executor executor) {
        Set<String> seen = new HashSet<>();
        for (Schema schema : schemas) {
            if (!seen.add(schema.component())) {
                throw new IllegalArgumentException("Two schemas for component '" + schema.component() + "'");
            }
        }
        Database database = new Database(backend, executor);
        return database.submit(() -> {
            try {
                database.connection = backend.open();
                database.connection.setAutoCommit(false);
                database.migrate(schemas);
                return database;
            } catch (SQLException | RuntimeException | LinkageError e) {
                // LinkageError:驱动的类或原生库没装上。它和连不上是同一件事——库开不了——所以同样收成开库失败,不让它从车道上漏出去
                database.discardConnection(e);
                throw e instanceof StoreException stored ? stored : new StoreException("Cannot open database", e);
            }
        });
    }

    /** 在一个事务里跑 {@code work}:正常返回就提交,抛异常就回滚并让 future 以 {@link StoreException} 失败(原因保留)。 */
    public <T> CompletableFuture<T> write(Function<Tx, T> work) {
        return submit(() -> transact("write", work));
    }

    /** 在同一条车道上读;拿到的句柄写不了。 */
    public <T> CompletableFuture<T> read(Function<Reads, T> work) {
        return submit(() -> {
            requireOpen();
            try {
                try {
                    return work.apply(new Session(connection).reading());
                } finally {
                    connection.rollback();
                }
            } catch (SQLException | RuntimeException e) {
                throw new StoreException("read failed", e);
            }
        });
    }

    /** 让磁盘上的主文件完整,见 {@link Backend#settle}。世界存盘时调。 */
    public CompletableFuture<Void> settle() {
        return submit(() -> {
            requireOpen();
            try {
                backend.settle(connection);
            } catch (SQLException e) {
                throw new StoreException("Cannot settle database", e);
            }
            return null;
        });
    }

    /** 车道里已交的活都做完之后关连接;之后再交的活都以 {@link StoreException} 失败。重复关无害。 */
    public CompletableFuture<Void> close() {
        return submit(() -> {
            if (connection != null) {
                try {
                    connection.close();
                } catch (SQLException e) {
                    throw new StoreException("Cannot close database", e);
                } finally {
                    connection = null;
                }
            }
            return null;
        });
    }

    /** 把一份活交给车道;它抛出的任何东西都变成 future 的失败(连 {@link Error} 在内),没有谁会一直等下去。 */
    private <T> CompletableFuture<T> submit(Supplier<T> job) {
        CompletableFuture<T> result = new CompletableFuture<>();
        lane.execute(() -> {
            try {
                result.complete(job.get());
            } catch (Throwable e) {
                result.completeExceptionally(e);
            }
        });
        return result;
    }

    private void requireOpen() {
        if (connection == null) {
            throw new StoreException("Database is closed");
        }
    }

    /**
     * 一个事务:{@code what} 说这是哪件事,出错时写进消息。提交后按登记顺序跑 {@link Tx#afterCommit} 的回调。
     * 写与迁移都走这一处,提交与回滚只有这一种写法。
     */
    private <T> T transact(String what, Function<Tx, T> work) {
        requireOpen();
        Session session = new Session(connection);
        T result;
        try {
            result = work.apply(session);
            connection.commit();
        } catch (SQLException | RuntimeException e) {
            try {
                connection.rollback();
            } catch (SQLException rollbackFailed) {
                e.addSuppressed(rollbackFailed);
            }
            throw new StoreException(what + " failed and was rolled back", e);
        }
        // 回调一个不落地跑完:库里已经有了这次改动,哪个副本没换上就和库对不上,所以前一个抛了也不拦后面的
        StoreException callbackFailed = null;
        for (Runnable callback : session.afterCommitCallbacks()) {
            try {
                callback.run();
            } catch (RuntimeException e) {
                if (callbackFailed == null) {
                    callbackFailed = new StoreException(what + " was committed, but an afterCommit callback failed", e);
                } else {
                    callbackFailed.addSuppressed(e);
                }
            }
        }
        if (callbackFailed != null) {
            throw callbackFailed;
        }
        return result;
    }

    /** 建版本表,先确认没有哪个部件的版本比代码新,再按部件把没跑过的步骤一步一个事务地跑完。 */
    private void migrate(List<Schema> schemas) {
        transact("creating the version table", tx -> tx.update(
                "CREATE TABLE IF NOT EXISTS " + VERSION_TABLE
                        + " (component VARCHAR(255) PRIMARY KEY, version INTEGER NOT NULL)"));
        Map<String, Integer> recorded = new HashMap<>();
        for (Map.Entry<String, Integer> row : recordedVersions()) {
            recorded.put(row.getKey(), row.getValue());
        }
        for (Schema schema : schemas) {
            int have = recorded.getOrDefault(schema.component(), 0);
            if (have > schema.steps().size()) {
                throw new StoreException("Component '" + schema.component() + "' is at schema version " + have
                        + " in this database but this build only knows " + schema.steps().size()
                        + "; the data was written by a newer build");
            }
        }
        for (Schema schema : schemas) {
            int have = recorded.getOrDefault(schema.component(), 0);
            for (int number = have + 1; number <= schema.steps().size(); number++) {
                Step step = schema.steps().get(number - 1);
                int stepNumber = number;
                transact("migration of component '" + schema.component() + "' step " + number, tx -> {
                    step.apply(tx);
                    recordVersion(tx, schema.component(), stepNumber);
                    return null;
                });
            }
        }
    }

    private List<Map.Entry<String, Integer>> recordedVersions() {
        return transact("reading the version table", tx -> tx.query("SELECT component, version FROM " + VERSION_TABLE,
                row -> Map.entry(row.getString("component"), row.getInt("version"))));
    }

    /** 更新版本;没有这一行(第一步)就插入。写只有车道这一条,所以"先改后插"之间没有别人。 */
    private static void recordVersion(Tx tx, String component, int version) {
        if (tx.update("UPDATE " + VERSION_TABLE + " SET version = ? WHERE component = ?", version, component) == 0) {
            tx.update("INSERT INTO " + VERSION_TABLE + " (component, version) VALUES (?, ?)", component, version);
        }
    }

    /** 开库失败:把已经连上的连接关掉,关不掉的原因附在失败上。 */
    private void discardConnection(Throwable cause) {
        if (connection == null) {
            return;
        }
        try {
            connection.close();
        } catch (SQLException e) {
            cause.addSuppressed(e);
        } finally {
            connection = null;
        }
    }
}
