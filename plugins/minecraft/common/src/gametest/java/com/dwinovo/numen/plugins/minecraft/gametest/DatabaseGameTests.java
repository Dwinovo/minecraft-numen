package com.dwinovo.numen.plugins.minecraft.gametest;

import com.dwinovo.numen.api.gametest.Checks;
import com.dwinovo.numen.api.database.WorldDatabase;
import com.dwinovo.numen.api.db.Database;
import com.dwinovo.numen.api.home.Homes;
import com.dwinovo.numen.api.database.LegacySavedData;
import com.dwinovo.numen.api.permission.PermissionStore;
import com.dwinovo.numen.api.records.QueueBook;
import com.dwinovo.numen.permission.Edit;
import com.dwinovo.numen.permission.PermissionBook;
import com.dwinovo.numen.permission.Settings;
import com.dwinovo.numen.permission.Tier;
import com.dwinovo.numen.permission.Verb;
import com.dwinovo.numen.api.gametest.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.level.saveddata.SavedData;

import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;

import static com.dwinovo.numen.plugins.minecraft.gametest.GameTestKit.steps;

/** 世界的数据库:测试服务器启动时开的那一个,经一本账写、读,存盘收口之后文件在世界的 Numen 目录里。 */
public class DatabaseGameTests {

    /** 写一条队列条目再读回、收口、清掉;每一步都是等 future 完成,不在服务器线程上阻塞。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_db")
    public static void the_world_database_is_open_and_serves_writes_reads_and_settles(GameTestHelper helper) {
        var server = helper.getLevel().getServer();
        Database database = WorldDatabase.of(server);
        String companion = "gametest-" + UUID.randomUUID();
        AtomicReference<CompletableFuture<List<QueueBook.Entry>>> read = new AtomicReference<>();
        AtomicReference<CompletableFuture<Void>> settled = new AtomicReference<>();
        AtomicReference<CompletableFuture<Void>> cleaned = new AtomicReference<>();

        steps(helper)
                .thenExecute(() -> read.set(database
                        .write(tx -> QueueBook.push(tx, companion, "gametest", "hello"))
                        .thenCompose(seq -> database.read(r -> QueueBook.all(r, companion)))))
                .thenWaitUntil(() -> {
                    Checks.assertTrue(helper, read.get().isDone(), "the write and read have not finished");
                    List<QueueBook.Entry> entries = read.get().join();
                    Checks.assertTrue(helper, entries.equals(List.of(new QueueBook.Entry(1, "gametest", "hello"))),
                            "the entry did not read back: " + entries);
                })
                .thenExecute(() -> settled.set(database.settle()))
                .thenWaitUntil(() -> {
                    Checks.assertTrue(helper, settled.get().isDone(), "settle has not finished");
                    settled.get().join();
                    Checks.assertTrue(helper, Files.isRegularFile(Homes.of(server).world().resolve("numen.db")),
                            "numen.db is not in the world's Numen directory");
                })
                .thenExecute(() -> cleaned.set(database.write(tx -> {
                    QueueBook.forget(tx, companion);
                    return null;
                })))
                .thenWaitUntil(() -> {
                    Checks.assertTrue(helper, cleaned.get().isDone(), "the clean-up has not finished");
                    cleaned.get().join();
                })
                .thenSucceed();
    }

    /** 主人的设置改一下,同样的改动经写车道落进世界库;她被遣散时库里她的行也没了。等的是 future,不在服务器线程上阻塞。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_db")
    public static void a_permission_change_reaches_the_world_database_and_dismissal_removes_it(GameTestHelper helper) {
        var server = helper.getLevel().getServer();
        Database database = WorldDatabase.of(server);
        UUID owner = UUID.randomUUID();
        UUID companion = UUID.randomUUID();
        Settings expected = Settings.FACTORY.withTier(Verb.BREAK, Tier.DENY).withName(Verb.COMMAND, "msg");
        AtomicReference<CompletableFuture<Map<String, Map<String, Settings>>>> read = new AtomicReference<>();

        steps(helper)
                .thenExecute(() -> {
                    PermissionStore store = PermissionStore.of(server, owner);
                    store.edit(companion, new Edit.SetTier(Verb.BREAK, Tier.DENY));
                    store.edit(companion, new Edit.Add(Verb.COMMAND, "msg"));
                    read.set(database.read(PermissionBook::readAll));
                })
                .thenWaitUntil(() -> {
                    Checks.assertTrue(helper, read.get().isDone(), "the read has not finished");
                    Checks.assertTrue(helper, expected.equals(read.get().join().getOrDefault(owner.toString(), Map.of()).get(companion.toString())),
                            "the settings did not reach the database: " + read.get().join());
                })
                .thenExecute(() -> {
                    PermissionStore.dismissed(server, companion);
                    com.dwinovo.numen.api.database.Forgetting.companions(server, c -> owner.toString(), notice -> { }, List.of(companion));
                    read.set(database.read(PermissionBook::readAll));
                })
                .thenWaitUntil(() -> {
                    Checks.assertTrue(helper, read.get().isDone(), "the read has not finished");
                    Checks.assertTrue(helper, !read.get().join().containsKey(owner.toString()),
                            "the dismissed companion's rows are still in the database: " + read.get().join());
                    Checks.assertTrue(helper, PermissionStore.of(server, owner).settingsOf(companion).equals(Settings.FACTORY),
                            "the working copy still holds the dismissed companion's settings");
                })
                .thenSucceed();
    }

    /**
     * 旧存档数据文件就在原版写它的地方、用原版的包装:让原版自己存一份,再按 {@link LegacySavedData} 的读法读回内容。
     * 数据库开在世界加载之前,导入旧文件只能直接读磁盘,这里钉的是"读的位置与包装和原版写的一致"。
     */
    @GameTest(template = "floor16", timeoutTicks = 100, batch = "numen_db")
    public static void legacy_saved_data_is_read_from_where_vanilla_writes_it(GameTestHelper helper) {
        var server = helper.getLevel().getServer();
        String name = "numen_gametest_legacy_" + UUID.randomUUID();
        LegacySavedData files = LegacySavedData.of(server);
        SavedData saved = new SavedData() {};
        SavedDataType<SavedData> type = new SavedDataType<>(
                net.minecraft.resources.Identifier.fromNamespaceAndPath("numen", name.substring("numen_".length())), () -> saved,
                CompoundTag.CODEC.xmap(tag -> saved, data -> {
                    CompoundTag tag = new CompoundTag();
                    tag.putString("kept", "yes");
                    return tag;
                }), DataFixTypes.SAVED_DATA_RANDOM_SEQUENCES);

        steps(helper)
                .thenExecute(() -> {
                    var storage = server.overworld().getDataStorage();
                    storage.set(type, saved);
                    saved.setDirty();
                    storage.saveAndJoin();
                })
                .thenWaitUntil(() -> {
                    Checks.assertTrue(helper, Files.isRegularFile(files.file(name)), "vanilla has not written " + files.file(name));
                    Checks.assertTrue(helper, files.names("numen_gametest_legacy_").contains(name), "the saved data is not listed");
                    Checks.assertTrue(helper, files.read(name).map(read -> "yes".equals(read.getStringOr("kept", ""))).orElse(false), "the saved data did not read back");
                })
                .thenExecute(() -> {
                    try {
                        Files.deleteIfExists(files.file(name));
                    } catch (java.io.IOException e) {
                        throw new java.io.UncheckedIOException(e);
                    }
                })
                .thenSucceed();
    }
}
