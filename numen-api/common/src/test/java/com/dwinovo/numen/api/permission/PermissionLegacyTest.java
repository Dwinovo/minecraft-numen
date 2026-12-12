package com.dwinovo.numen.api.permission;

import com.dwinovo.numen.api.database.LegacySavedData;
import com.dwinovo.numen.api.db.Database;
import com.dwinovo.numen.api.db.Engine;
import com.dwinovo.numen.permission.PermissionBook;
import com.dwinovo.numen.permission.Settings;
import com.dwinovo.numen.permission.Tier;
import com.dwinovo.numen.permission.Verb;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.StringTag;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 有数据库以前的权限存档:读出里面的设置、读不通的项跳过,导入进库,同一批文件导入几次行都一样。 */
class PermissionLegacyTest {

    private final UUID owner = UUID.randomUUID();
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

    private CompoundTag save() {
        CompoundTag ariaTiers = new CompoundTag();
        ariaTiers.putString("break", "deny");
        ariaTiers.putString("drop", "allow");
        ListTag stones = new ListTag();
        stones.add(StringTag.valueOf("minecraft:stone"));
        stones.add(StringTag.valueOf("minecraft:dirt"));
        CompoundTag ariaNames = new CompoundTag();
        ariaNames.put("break", stones);
        CompoundTag aria = new CompoundTag();
        aria.put("tiers", ariaTiers);
        aria.put("names", ariaNames);

        CompoundTag beaTiers = new CompoundTag();
        beaTiers.putString("attack", "ask");
        CompoundTag bea = new CompoundTag();
        bea.put("tiers", beaTiers);

        CompoundTag companions = new CompoundTag();
        companions.put(this.aria.toString(), aria);
        companions.put(this.bea.toString(), bea);
        CompoundTag tag = new CompoundTag();
        tag.put("companions", companions);
        return tag;
    }

    @Test
    void entriesWithAVerbOrTierWeDoNotKnowAreLeftOutAndTheRestIsRead() {
        CompoundTag tiers = new CompoundTag();
        tiers.putString("break", "deny");
        tiers.putString("dig", "deny");
        tiers.putString("drop", "maybe");
        ListTag stale = new ListTag();
        stale.add(StringTag.valueOf("x"));
        CompoundTag names = new CompoundTag();
        names.put("dig", stale);
        CompoundTag one = new CompoundTag();
        one.put("tiers", tiers);
        one.put("names", names);
        CompoundTag companions = new CompoundTag();
        companions.put(aria.toString(), one);
        companions.put("not-a-uuid", new CompoundTag());
        CompoundTag tag = new CompoundTag();
        tag.put("companions", companions);

        Map<UUID, Settings> read = PermissionLegacy.decode(tag);

        assertEquals(Map.of(aria, Settings.FACTORY.withTier(Verb.BREAK, Tier.DENY)), read);
        assertEquals(Tier.ASK, read.get(aria).tier(Verb.DROP), "读不通的档位按出厂的");
    }

    @Test
    void anOlderSaveWithRulesAndModesYieldsNothing() {
        CompoundTag modes = new CompoundTag();
        modes.putString(UUID.randomUUID().toString(), "observe");
        ListTag ask = new ListTag();
        ask.add(StringTag.valueOf("break(owner)"));
        CompoundTag tag = new CompoundTag();
        tag.put("modes", modes);
        tag.put("ask", ask);

        assertTrue(PermissionLegacy.decode(tag).isEmpty());
    }

    @Test
    void theImportBringsInEveryOwnersFileAndRunningItAgainChangesNothing(@TempDir Path dir) throws Exception {
        Path data = dir.resolve("world").resolve("data");
        UUID second = UUID.randomUUID();
        writeSavedData(data, "numen_permissions_" + owner, save());
        writeSavedData(data, "numen_permissions_" + second, save());
        writeSavedData(data, "numen_permissions_not-an-owner", save());
        writeSavedData(data, "numen_companions", new CompoundTag());
        LegacySavedData files = new LegacySavedData(data);
        Settings expectedAria = Settings.FACTORY.withTier(Verb.BREAK, Tier.DENY).withTier(Verb.DROP, Tier.ALLOW)
                .withName(Verb.BREAK, "minecraft:stone").withName(Verb.BREAK, "minecraft:dirt");
        Settings expectedBea = Settings.FACTORY.withTier(Verb.ATTACK, Tier.ASK);
        Map<String, Map<String, Settings>> expected = Map.of(
                owner.toString(), Map.of(aria.toString(), expectedAria, bea.toString(), expectedBea),
                second.toString(), Map.of(aria.toString(), expectedAria, bea.toString(), expectedBea));

        ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
        Database database = Database.open(Engine.SQLITE.backend(dir),
                List.of(PermissionBook.schema(PermissionLegacy.importFrom(files))), executor).get(10, TimeUnit.SECONDS);
        try {
            assertEquals(expected, database.read(PermissionBook::readAll).get(10, TimeUnit.SECONDS));

            database.write(tx -> {
                PermissionLegacy.importFrom(files).apply(tx);
                return null;
            }).get(10, TimeUnit.SECONDS);
            assertEquals(expected, database.read(PermissionBook::readAll).get(10, TimeUnit.SECONDS));
        } finally {
            database.close().get(10, TimeUnit.SECONDS);
            executor.shutdown();
        }
        assertTrue(Files.exists(new LegacySavedData(data).file("numen_permissions_" + owner)), "旧文件原样留着");
    }

    @Test
    void withNoOldFilesTheImportDoesNothing(@TempDir Path dir) throws Exception {
        ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
        Database database = Database.open(Engine.SQLITE.backend(dir),
                List.of(PermissionBook.schema(PermissionLegacy.importFrom(new LegacySavedData(dir.resolve("nothing"))))),
                executor).get(10, TimeUnit.SECONDS);
        try {
            assertTrue(database.read(PermissionBook::readAll).get(10, TimeUnit.SECONDS).isEmpty());
        } finally {
            database.close().get(10, TimeUnit.SECONDS);
            executor.shutdown();
        }
    }
}
