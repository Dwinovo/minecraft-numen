package com.dwinovo.numen.api.permission;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.database.WorldDatabase;
import com.dwinovo.numen.api.db.Database;
import com.dwinovo.numen.api.db.Tx;
import com.dwinovo.numen.api.platform.ServerLifecycle;
import com.dwinovo.numen.permission.Edit;
import com.dwinovo.numen.permission.PermissionBook;
import com.dwinovo.numen.permission.Preset;
import com.dwinovo.numen.permission.Settings;

import net.minecraft.server.MinecraftServer;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * 每主人一份:他手下每只同伴的设置({@link Settings}:八个档位加每种动作一张"不用问"的名单)。命令、面板、她改设置的 API
 * 与"以后都允许"都只经这里的公开方法改它。
 *
 * <p>设置是不可变的 {@link Settings},每次改动换一份新的:{@link Permission#gateFor} 在主线程取走引用,搜索线程拿着读,
 * 不会读到改了一半的表。没设过的同伴是出厂的({@link Settings#FACTORY})。
 *
 * <p>存放:世界数据库的 {@link PermissionBook}。内存里这一份是工作副本:服务器开始启动时从库里一次读齐
 * ({@link #register} 接的那一步,排在开库之后、世界与同伴起来之前),之后读都走内存;每次改动换掉内存里的值,
 * 同时把同样的改动排进数据库的写车道({@link #put}),服务器线程不等它。写失败记一条错误日志,这次改动到下次重启就没了。
 *
 * <p>线程:{@link #of} 任何线程;读写设置在服务器主线程。
 */
public final class PermissionStore {

    private record Loaded(MinecraftServer server, Map<UUID, PermissionStore> stores) {
    }

    /** 这台服务器的各主人的设置;服务器停止时丢掉。 */
    private static volatile Loaded current;

    private final UUID owner;
    private final Database database;
    private final Map<UUID, Settings> settings;

    /** 一位主人的设置,{@code loaded} 是库里读出来的、他手下各同伴的设置。 */
    public PermissionStore(UUID owner, Database database, Map<UUID, Settings> loaded) {
        this.owner = owner;
        this.database = database;
        this.settings = new HashMap<>(loaded);
    }

    /** 模组初始化时调一次,必须排在 {@link WorldDatabase#register} 之后:读库那一步要在开库那一步之后跑。 */
    public static void register() {
        ServerLifecycle.onStarting(PermissionStore::load);
        ServerLifecycle.onStopped(() -> current = null);
    }

    /**
     * 开始启动时把整张账读进内存并等它读完(这是启动,等得起)。早于世界加载,所以任何读设置的地方——命令、面板、同伴的任何一个动作——
     * 都在它之后。读不通抛出,服务器起不来,原因保留。
     */
    private static void load(MinecraftServer server) {
        current = new Loaded(server, new ConcurrentHashMap<>(readStores(WorldDatabase.of(server))));
    }

    /** 整张账读出来,每位有设置的主人一份。 */
    static Map<UUID, PermissionStore> readStores(Database database) {
        Map<String, Map<String, Settings>> all;
        try {
            all = database.read(PermissionBook::readAll).join();
        } catch (CompletionException e) {
            throw new IllegalStateException("Cannot load the permission settings from the world database", e.getCause());
        }
        Map<UUID, PermissionStore> stores = new HashMap<>();
        all.forEach((owner, companions) -> {
            Map<UUID, Settings> byCompanion = new HashMap<>();
            companions.forEach((companion, one) -> byCompanion.put(UUID.fromString(companion), one));
            stores.put(UUID.fromString(owner), new PermissionStore(UUID.fromString(owner), database, byCompanion));
        });
        return stores;
    }

    /**
     * 存档用的编解码:读之前先把旧行改写成新名字({@link #migrate}),改写过的那份标脏、重新落盘;写就是 {@link #CODEC}。
     * 存储层自己驱动读写,读不懂的行由它记一条错误日志、不进表,整份读不出来落回构造器。
     */
    static final Codec<PermissionStore> STORED = Codec.of(CODEC, new Decoder<>() {
        @Override
        public <T> DataResult<Pair<PermissionStore, T>> decode(DynamicOps<T> ops, T input) {
            Tag tag = ops.convertTo(NbtOps.INSTANCE, input);
            boolean rewritten = tag instanceof CompoundTag compound && migrate(compound);
            return CODEC.decode(NbtOps.INSTANCE, tag).map(decoded -> {
                if (rewritten) {
                    decoded.getFirst().setDirty();
                }
                return Pair.of(decoded.getFirst(), input);
            });
        }
    });

    public static PermissionStore of(MinecraftServer server, UUID owner) {
        Loaded loaded = current;
        if (loaded == null || loaded.server() != server) {
            throw new IllegalStateException("The permission settings are not loaded for this server");
        }
        return loaded.stores().computeIfAbsent(owner, o -> new PermissionStore(o, WorldDatabase.of(server), Map.of()));
    }

    /** 这只同伴被遣散了:她在每位主人手下的设置都不再留,内存与库里一起。 */
    public static void dismissed(MinecraftServer server, UUID companion) {
        Loaded loaded = current;
        if (loaded == null || loaded.server() != server) {
            throw new IllegalStateException("The permission settings are not loaded for this server");
        }
        for (PermissionStore store : loaded.stores().values()) {
            if (store.settings.remove(companion) != null) {
                PermissionFeed.changed(store.owner);
            }
        }
    }

    /** 这只同伴的设置;没设过是出厂的。 */
    public Settings settingsOf(UUID companion) {
        return settings.getOrDefault(companion, Settings.FACTORY);
    }

    /** 做一次改动。 */
    public void edit(UUID companion, Edit edit) {
        put(companion, edit.applyTo(settingsOf(companion)));
    }

    /** 套一个预设。 */
    public void preset(UUID companion, Preset preset) {
        put(companion, settingsOf(companion).with(preset));
    }

    /** "以后都允许":每一项记进它那种动作的名单,已经有的不重复。 */
    public void remember(UUID companion, List<Settings.Entry> entries) {
        Settings now = settingsOf(companion);
        for (Settings.Entry entry : entries) {
            now = now.withName(entry.verb(), entry.name());
        }
        put(companion, now);
    }

    /** 所有改动的唯一出口:换掉内存里的值、叫一声面板、把同一份设置排进写车道(车道保证先后)。 */
    private void put(UUID companion, Settings next) {
        if (!next.equals(settingsOf(companion))) {
            settings.put(companion, next);
            PermissionFeed.changed(owner);
            WorldDatabase.keep(database, "saving the settings of companion " + companion + " for owner " + owner,
                    tx -> PermissionBook.replace(tx, owner.toString(), companion.toString(), next));
        }
    }

}
