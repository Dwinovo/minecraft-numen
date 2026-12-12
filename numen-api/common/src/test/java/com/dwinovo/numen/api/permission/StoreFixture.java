package com.dwinovo.numen.api.permission;

import com.dwinovo.numen.api.db.Database;
import com.dwinovo.numen.api.db.Engine;
import com.dwinovo.numen.api.db.Schema;
import com.dwinovo.numen.permission.PermissionBook;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** 测试用的一个真库加其上的权限设置:{@code dir} 里的 SQLite,账的导入步骤是空的。 */
public final class StoreFixture implements AutoCloseable {

    private static final Schema SCHEMA = PermissionBook.schema(tx -> {
    });

    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    private final Database database;

    public StoreFixture(Path dir) throws Exception {
        database = Database.open(Engine.SQLITE.backend(dir), List.of(SCHEMA), executor).get(10, TimeUnit.SECONDS);
    }

    public Database database() {
        return database;
    }

    /** 这位主人此刻的设置:没有设置的主人是空的一份。 */
    public PermissionStore storeOf(UUID owner) {
        return new PermissionStore(owner, database, Map.of());
    }

    /** 车道上已交的写都落下去。 */
    public void settle() throws Exception {
        database.read(reads -> null).get(10, TimeUnit.SECONDS);
    }

    @Override
    public void close() throws Exception {
        database.close().get(10, TimeUnit.SECONDS);
        executor.shutdown();
    }
}
