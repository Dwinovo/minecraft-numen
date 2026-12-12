package com.dwinovo.numen.api.task;

import com.dwinovo.numen.api.database.LegacySavedData;
import com.dwinovo.numen.api.db.Database;
import com.dwinovo.numen.api.db.Engine;
import com.dwinovo.numen.api.records.TimerBook;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 有数据库以前她给自己定的提醒:读出里面的每一项、读不通的项跳过,导入进库成为她自己定的提醒,同一个文件导入几次行都一样。 */
class TimerLegacyTest {

    private final UUID aria = UUID.randomUUID();
    private final UUID bea = UUID.randomUUID();

    /** 原版存档数据的包装:gzip 的 NBT,内容在 data 一项里。 */
    private static void writeSavedData(Path dataDir, String name, CompoundTag content) throws IOException {
        Path file = new LegacySavedData(dataDir).file(name);
        Files.createDirectories(file.getParent());
        CompoundTag wrapper = new CompoundTag();
        wrapper.put("data", content);
        wrapper.putInt("DataVersion", 3955);
        NbtIo.writeCompressed(wrapper, file);
    }

    private static CompoundTag timer(String id, String companion, long due, String reason) {
        CompoundTag t = new CompoundTag();
        t.putString("id", id);
        t.putString("companion", companion);
        t.putLong("due", due);
        t.putString("reason", reason);
        return t;
    }

    private CompoundTag save() {
        ListTag list = new ListTag();
        list.add(timer("tm3", aria.toString(), 4_000, "收铁"));
        list.add(timer("tm7", bea.toString(), 9_000, "看小麦"));
        CompoundTag tag = new CompoundTag();
        tag.put("timers", list);
        tag.putLong("nextId", 8);
        return tag;
    }

    @Test
    void anItemWeCannotReadIsLeftOutAndTheRestIsRead() {
        ListTag list = new ListTag();
        list.add(timer("tm1", aria.toString(), 100, "好的"));
        list.add(timer("tm2", "not-a-uuid", 100, "坏的"));
        CompoundTag noDue = new CompoundTag();
        noDue.putString("id", "tm3");
        list.add(noDue);
        CompoundTag tag = new CompoundTag();
        tag.put("timers", list);

        assertEquals(List.of(new TimerLegacy.Old("tm1", aria, 100, "好的")), TimerLegacy.decode(tag));
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void theImportBringsInEveryTimerAsHersAndRunningItAgainChangesNothing(Engine engine, @TempDir Path dir) throws Exception {
        Path data = dir.resolve("world").resolve("data");
        writeSavedData(data, TimerLegacy.DATA_NAME, save());
        LegacySavedData files = new LegacySavedData(data);
        TimerBook.Timer expectedAria = new TimerBook.Timer("tm3", 4_000, OptionalLong.empty(), "收铁", Timers.BY_HER);
        TimerBook.Timer expectedBea = new TimerBook.Timer("tm7", 9_000, OptionalLong.empty(), "看小麦", Timers.BY_HER);

        ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
        Database database = Database.open(engine.backend(dir), List.of(TimerBook.schema(TimerLegacy.importFrom(files))), executor)
                .get(10, TimeUnit.SECONDS);
        try {
            assertEquals(List.of(new TimerBook.Owned(aria.toString(), expectedAria), new TimerBook.Owned(bea.toString(), expectedBea))
                    .stream().sorted(java.util.Comparator.comparing(TimerBook.Owned::companion)).toList(),
                    database.read(TimerBook::all).get(10, TimeUnit.SECONDS).stream()
                            .sorted(java.util.Comparator.comparing(TimerBook.Owned::companion)).toList());

            database.write(tx -> {
                TimerLegacy.importFrom(files).apply(tx);
                return null;
            }).get(10, TimeUnit.SECONDS);
            assertEquals(2, database.read(TimerBook::all).get(10, TimeUnit.SECONDS).size());

            Timers timers = Timers.load(database);
            assertEquals(List.of(expectedAria), timers.list(aria), "the old id is kept and the reminder is hers");
        } finally {
            database.close().get(10, TimeUnit.SECONDS);
            executor.shutdown();
        }
        assertTrue(Files.exists(new LegacySavedData(data).file(TimerLegacy.DATA_NAME)), "旧文件原样留着");
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void withNoOldFileTheImportDoesNothing(Engine engine, @TempDir Path dir) throws Exception {
        ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
        Database database = Database.open(engine.backend(dir),
                List.of(TimerBook.schema(TimerLegacy.importFrom(new LegacySavedData(dir.resolve("nothing"))))), executor)
                .get(10, TimeUnit.SECONDS);
        try {
            assertTrue(database.read(TimerBook::all).get(10, TimeUnit.SECONDS).isEmpty());
        } finally {
            database.close().get(10, TimeUnit.SECONDS);
            executor.shutdown();
        }
    }
}
