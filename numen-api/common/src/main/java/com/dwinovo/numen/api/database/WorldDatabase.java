package com.dwinovo.numen.api.database;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.NumenIo;
import com.dwinovo.numen.api.db.Database;
import com.dwinovo.numen.api.db.Schema;
import com.dwinovo.numen.api.db.Tx;
import com.dwinovo.numen.api.db.sqlite.SqliteBackend;
import com.dwinovo.numen.api.entity.RosterLegacy;
import com.dwinovo.numen.api.home.Homes;
import com.dwinovo.numen.api.permission.PermissionLegacy;
import com.dwinovo.numen.api.platform.ServerLifecycle;
import com.dwinovo.numen.api.records.MemoryBook;
import com.dwinovo.numen.api.records.PeopleBook;
import com.dwinovo.numen.api.records.QueueBook;
import com.dwinovo.numen.api.records.RosterBook;
import com.dwinovo.numen.api.records.StreamBook;
import com.dwinovo.numen.api.records.TimerBook;
import com.dwinovo.numen.api.seat.LegacyConversations;
import com.dwinovo.numen.api.social.Social;
import com.dwinovo.numen.api.task.TimerLegacy;
import com.dwinovo.numen.permission.PermissionBook;
import net.minecraft.server.MinecraftServer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * 这台运行中的服务器的世界数据库(docs/adr/runtime/0012):{@code <存档>/numen/numen.db},一个世界一个文件,后端是 SQLite。
 *
 * <p>生命周期:服务器开始启动时开库并迁移到位(世界加载之前、同伴与座位起来之前,等它开好再往下;开不了就让服务器起不来),
 * 世界存盘时让库收口(不等),服务器停止、写车道排空之后关库。库在 {@link NumenIo#executor()} 上跑,和各写车道是同一批后台线程。
 *
 * <p>线程:{@link #of} 任何线程;除开库与关库这两处一次性的等待之外,没有哪条路径在服务器线程上等数据库的 future。
 */
public final class WorldDatabase {

    /** 库文件在世界存档的 Numen 目录里的名字。 */
    private static final String FILE = "numen.db";
    /** SQLite 的原生库解压到服务器配置目录下这个子目录:它是随时能重建的本机文件,不放进存档,也不用系统临时目录。 */
    private static final String NATIVE_DIR = "native";

    /** 已登记的部件:库里有哪些表只由这一张清单决定。数据库之前就有数据的部件带着它们的导入一步,旧数据在 {@code legacy} 指的存档数据与 {@code homes} 指的目录里。 */
    private static List<Schema> schemas(Homes homes, LegacySavedData legacy) {
        return List.of(StreamBook.schema(new LegacyConversations(legacy, homes.world())),
                MemoryBook.SCHEMA, QueueBook.SCHEMA, RosterBook.schema(RosterLegacy.importFrom(legacy)),
                TimerBook.schema(TimerLegacy.importFrom(legacy)),
                PermissionBook.schema(PermissionLegacy.importFrom(legacy)), Social.SCHEMA, PeopleBook.SCHEMA);
    }

    private record Open(MinecraftServer server, Database database) {
    }

    private static volatile Open current;

    private WorldDatabase() {}

    /** 模组初始化时调一次:把开库、收口、关库接到服务器的起停与存盘上。 */
    public static void register() {
        ServerLifecycle.onStarting(WorldDatabase::open);
        ServerLifecycle.onSaved(WorldDatabase::settle);
        ServerLifecycle.afterStopped(WorldDatabase::close);
    }

    /**
     * 内存里已经生效的一次改动,按交来的先后写进库。服务器线程上有工作副本的小表(名册、权限设置、定时)都这样落:改动当场在内存里生效,
     * 同一份改动排进数据库的车道;写不进去记一条错误——内存里这次改动还在,重启后就没了。不重试,也没有第二条路。
     *
     * @param what 这次改的是什么,写进错误日志
     */
    public static void keep(Database database, String what, Consumer<Tx> change) {
        database.write(tx -> {
            change.accept(tx);
            return null;
        }).whenComplete((done, error) -> {
            if (error != null) {
                Constants.LOG.error("[numen-db] {} failed; the change is kept in memory but lost at the next restart", what, error);
            }
        });
    }

    /** 这台服务器的数据库;服务器没开库(还没启动或已停止)是编程错误。 */
    public static Database of(MinecraftServer server) {
        Open open = current;
        if (open == null || open.server() != server) {
            throw new IllegalStateException("The world database is not open for this server");
        }
        return open.database();
    }

    /** 此刻库的车道上还有活没落下去:有就是一句说明,没有(或库没开)是 {@code null}。只读;GameTest 服务器每刻据此等库上的活落定。 */
    public static String busy() {
        Open open = current;
        return open == null || open.database().idle() ? null : "the world database lane is still working";
    }

    /** 开库并等它迁移完。失败抛出,服务器起不来,原因保留。 */
    private static void open(MinecraftServer server) {
        Homes homes = Homes.of(server);
        Path file = homes.world().resolve(FILE);
        Path nativeDir = homes.server().dir().resolve(NATIVE_DIR);
        try {
            Files.createDirectories(file.getParent());
            Database database = Database.open(new SqliteBackend(file, nativeDir), schemas(homes, LegacySavedData.of(server)), NumenIo.executor()).join();
            current = new Open(server, database);
        } catch (IOException | CompletionException e) {
            throw new IllegalStateException("Cannot open the world database " + file, e instanceof CompletionException ? e.getCause() : e);
        }
        Constants.LOG.info("[numen-db] opened {}", file.toAbsolutePath().normalize());
    }

    private static void settle(MinecraftServer server) {
        Open open = current;
        if (open == null || open.server() != server) {
            return;
        }
        open.database().settle().whenComplete((ignored, error) -> {
            if (error != null) {
                Constants.LOG.warn("[numen-db] settling the database after a world save failed", error);
            }
        });
    }

    /** 等库里已交的活做完再关,至多等写车道排空用的那么久。 */
    private static void close() {
        Open open = current;
        current = null;
        if (open == null) {
            return;
        }
        try {
            open.database().close().get(NumenIo.DRAIN_SECONDS, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            Constants.LOG.warn("[numen-db] the database did not close within {} seconds; the last few writes may not have landed", NumenIo.DRAIN_SECONDS);
        } catch (ExecutionException e) {
            Constants.LOG.warn("[numen-db] closing the database failed", e.getCause());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            Constants.LOG.warn("[numen-db] waiting for the database to close was interrupted; the last few writes may not have landed");
        }
    }
}
