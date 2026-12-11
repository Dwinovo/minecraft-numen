package com.dwinovo.numen.api.permission;

import com.dwinovo.numen.permission.Edit;
import com.dwinovo.numen.permission.PermissionBook;
import com.dwinovo.numen.permission.Preset;
import com.dwinovo.numen.permission.Settings;
import com.dwinovo.numen.permission.Tier;
import com.dwinovo.numen.permission.Verb;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 主人给每只同伴定的设置的家:没设过是出厂的;改动、预设、"以后都允许"换一份新的不可变设置并写穿到世界数据库;
 * 开服时从库里读回来的就是写进去的。
 */
class PermissionStoreTest {

    private final UUID owner = UUID.randomUUID();

    @Test
    void aCompanionNobodySetUpHasTheFactorySettings(@TempDir Path dir) throws Exception {
        try (StoreFixture fixture = new StoreFixture(dir)) {
            assertEquals(Settings.FACTORY, fixture.storeOf(owner).settingsOf(UUID.randomUUID()));
        }
    }

    @Test
    void editsPresetsAndRememberingChangeOnlyThatCompanion(@TempDir Path dir) throws Exception {
        try (StoreFixture fixture = new StoreFixture(dir)) {
            PermissionStore store = fixture.storeOf(owner);
            UUID aria = UUID.randomUUID();
            UUID bea = UUID.randomUUID();

            store.edit(aria, new Edit.SetTier(Verb.BREAK, Tier.DENY));
            store.remember(aria, List.of(new Settings.Entry(Verb.COMMAND, "msg"), new Settings.Entry(Verb.COMMAND, "msg")));
            assertEquals(Tier.DENY, store.settingsOf(aria).tier(Verb.BREAK));
            assertEquals(List.of("msg"), store.settingsOf(aria).names(Verb.COMMAND), "记住不重复");
            assertEquals(Settings.FACTORY, store.settingsOf(bea), "别的同伴不动");

            store.preset(aria, Preset.BYPASS);
            assertEquals(Tier.ALLOW, store.settingsOf(aria).tier(Verb.DROP));
            assertEquals(List.of("msg"), store.settingsOf(aria).names(Verb.COMMAND), "全放行不动名单");
            store.preset(aria, Preset.FACTORY);
            assertEquals(Settings.FACTORY, store.settingsOf(aria));
        }
    }

    @Test
    void everyChangeIsWrittenThroughAndLoadingReadsExactlyThatBack(@TempDir Path dir) throws Exception {
        try (StoreFixture fixture = new StoreFixture(dir)) {
            PermissionStore store = fixture.storeOf(owner);
            UUID aria = UUID.randomUUID();
            UUID bea = UUID.randomUUID();
            store.edit(aria, new Edit.SetTier(Verb.ATTACK, Tier.ASK));
            store.edit(aria, new Edit.SetTier(Verb.DROP, Tier.ALLOW));
            store.remember(aria, List.of(new Settings.Entry(Verb.BREAK, "minecraft:stone"),
                    new Settings.Entry(Verb.BREAK, "minecraft:dirt"), new Settings.Entry(Verb.ATTACK, "minecraft:zombie")));
            store.preset(bea, Preset.OBSERVE);
            store.edit(bea, new Edit.SetTier(Verb.PLACE, Tier.ASK));
            store.preset(bea, Preset.FACTORY);
            fixture.settle();

            PermissionStore loaded = PermissionStore.readStores(fixture.database()).get(owner);

            assertEquals(store.settingsOf(aria), loaded.settingsOf(aria));
            assertEquals(Settings.FACTORY, loaded.settingsOf(bea), "回到出厂的不留行");
            assertEquals(List.of("minecraft:stone", "minecraft:dirt"), loaded.settingsOf(aria).names(Verb.BREAK), "名单的先后也回来");
            assertEquals(Settings.FACTORY, loaded.settingsOf(UUID.randomUUID()));
        }
    }

    @Test
    void whatTheDatabaseHoldsIsWhatTheStoreStartsWith(@TempDir Path dir) throws Exception {
        try (StoreFixture fixture = new StoreFixture(dir)) {
            UUID aria = UUID.randomUUID();
            UUID other = UUID.randomUUID();
            Settings held = Settings.FACTORY.withTier(Verb.COMMAND, Tier.DENY).withName(Verb.USE_BLOCK, "minecraft:lever");
            fixture.database().write(tx -> {
                PermissionBook.replace(tx, owner.toString(), aria.toString(), held);
                PermissionBook.replace(tx, other.toString(), aria.toString(), Settings.FACTORY.withTier(Verb.BREAK, Tier.DENY));
                return null;
            }).get(10, TimeUnit.SECONDS);

            Map<UUID, PermissionStore> stores = PermissionStore.readStores(fixture.database());

            assertEquals(held, stores.get(owner).settingsOf(aria));
            assertEquals(Tier.DENY, stores.get(other).settingsOf(aria).tier(Verb.BREAK));
            assertEquals(Settings.FACTORY, stores.get(owner).settingsOf(UUID.randomUUID()));
        }
    }

    @Test
    void aFailedWriteLeavesTheWorkingCopyChangedAndDoesNotThrow(@TempDir Path dir) throws Exception {
        UUID aria = UUID.randomUUID();
        PermissionStore store;
        try (StoreFixture fixture = new StoreFixture(dir)) {
            store = fixture.storeOf(owner);
            fixture.database().close().get(10, TimeUnit.SECONDS);
            store.edit(aria, new Edit.SetTier(Verb.BREAK, Tier.DENY));
        }
        assertEquals(Tier.DENY, store.settingsOf(aria).tier(Verb.BREAK));
    }
}
