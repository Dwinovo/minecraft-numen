package com.dwinovo.numen.api.entity;

import com.dwinovo.numen.api.database.WorldDatabase;
import com.dwinovo.numen.api.db.Database;
import com.dwinovo.numen.api.entity.Attendance.Outside;
import com.dwinovo.numen.api.entity.Attendance.Why;
import com.dwinovo.numen.api.platform.ServerLifecycle;
import com.dwinovo.numen.api.records.RosterBook;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.CompletionException;

/**
 * Index of every companion that exists, keyed by companion UUID.
 * The companion BODY (inventory, position, owner) persists for free as a vanilla
 * player {@code .dat}, but vanilla never enumerates the {@code playerdata/}
 * folder for players that aren't logging in — so without this index we couldn't
 * know which companions to recreate, or who owns them, while they sit dormant.
 *
 * <p>The {@code dimension}/{@code pos} are a respawn hint (which level to construct
 * the body in); the {@code .dat} carries the authoritative restored state.
 *
 * <p>存放:世界数据库的 {@link RosterBook}。内存里这一份是工作副本:服务器开始启动时从库里一次读齐({@link #register} 接的那一步,
 * 排在开库之后、世界与同伴起来之前,所以世界加载、主人登录、座位与任何读名册的地方都在它之后),之后读都走内存;每次改动换掉内存里的值,
 * 同时把同样的改动排进数据库的写车道,服务器线程不等它。写失败记一条错误日志,这次改动到下次重启就没了。服务器停止时这份副本丢掉。
 *
 * <p>线程:内存里的条目是一张不可变的表,放在一个 volatile 引用里,每次改动整张换掉(名册很小);改动只在服务器主线程上做,
 * 任何线程读到的都是某一刻完整一致的快照(座位线程上的 {@code mayOpen} 就在读),拿着旧快照的读者不受后来改动的影响。
 */
@com.dwinovo.numen.api.Internal
public final class CompanionRegistry {

    /** One companion's catalog entry.
     *  {@code skinRef} = 她穿的是签名缓存里的哪一张(界面据此标出穿着的那张),空串 = 没有;
     *  {@code skinValue}/{@code skinSig} = 借来的正版皮肤(Mojang 签名的 textures 属性),
     *  空串 = 无皮肤,客户端回落原版默认皮肤(按 UUID 哈希抽取)。
     *  {@code outside} = 她被留在外面(主人下令下线的,或被外面的人或插件请出了服务器的,后者带当时说的理由),在主人再召唤她之前不重建。
     *  {@code leftAt} = 主人下令她下线那一刻的游戏时间(overworld 的 gameTime),再召唤回来时据此告诉她离开了多久;-1 = 没有这回事。
     *  死亡不进名册:她死了就由原版重生流程当场重生,没有"死着等复活"的状态。 */
    public record Entry(String name, UUID owner, ResourceKey<Level> dimension, BlockPos pos,
                        String skinValue, String skinSig, String skinRef, Outside outside, long leftAt) {

        /** A companion with no borrowed skin. */
        public Entry(String name, UUID owner, ResourceKey<Level> dimension, BlockPos pos) {
            this(name, owner, dimension, pos, "", "", "", Outside.NONE, -1L);
        }

        /** 刷新落点(休眠/移动时的 respawn 提示),皮肤原样保留。 */
        public Entry movedTo(ResourceKey<Level> dimension, BlockPos pos) {
            return new Entry(name, owner, dimension, pos, skinValue, skinSig, skinRef, outside, leftAt);
        }

        /** 换上 Mojang 签名的皮肤数据(value+signature)。 */
        public Entry withSkin(String value, String sig, String ref) {
            return new Entry(name, owner, dimension, pos,
                    value == null ? "" : value, sig == null ? "" : sig, ref == null ? "" : ref, outside, leftAt);
        }

        /** 换一个"留在外面"的状态({@link Outside#NONE} = 不在外面)。 */
        Entry outside(Outside next) {
            return new Entry(name, owner, dimension, pos, skinValue, skinSig, skinRef, next, leftAt);
        }

        /** 记下她被登出世界的游戏时间;-1 = 清掉。 */
        Entry leftAt(long at) {
            return new Entry(name, owner, dimension, pos, skinValue, skinSig, skinRef, outside, at);
        }

        /** 被服务器请出去时说的理由;不是服务器请出去的是空串。 */
        public String removedFor() {
            return outside.server() ? outside.reason() : "";
        }
    }

    private record Loaded(MinecraftServer server, CompanionRegistry registry) {
    }

    /** 这台服务器的名册;服务器停止时丢掉。 */
    private static volatile Loaded current;

    private final Database database;
    private volatile Map<UUID, Entry> entries = Map.of();
    /** 每只同伴主人选定的设置:设置的标识 → 选项的标识。和 {@link #entries} 一样整张换掉。 */
    private volatile Map<UUID, Map<String, String>> options = Map.of();
    private final String worldId;

    private CompanionRegistry(Database database, String worldId) {
        this.database = database;
        this.worldId = worldId;
    }

    /** 模组初始化时调一次,必须排在 {@link WorldDatabase#register} 之后:读库那一步要在开库那一步之后跑。 */
    public static void register() {
        ServerLifecycle.onStarting(server -> current = new Loaded(server, load(WorldDatabase.of(server))));
        ServerLifecycle.onStopped(() -> current = null);
    }

    private record Stored(List<RosterBook.Row> rows, Optional<String> worldId, Map<String, Map<String, String>> options) {
    }

    /**
     * 整张账读进内存并等它读完(这是启动,等得起)。库里还没有这个世界的身份(新世界)就当场生成一个存进去:身份在读名册的那一步里就定下,
     * 之后不再变。读不通或存不进抛出,服务器起不来,原因保留。
     */
    static CompanionRegistry load(Database database) {
        Stored stored;
        String worldId;
        try {
            stored = database.read(reads -> new Stored(RosterBook.all(reads), RosterBook.worldId(reads), RosterBook.options(reads))).join();
            worldId = stored.worldId().orElse(null);
            if (worldId == null) {
                String minted = UUID.randomUUID().toString();
                database.write(tx -> {
                    RosterBook.setWorldId(tx, minted);
                    return null;
                }).join();
                worldId = minted;
            }
        } catch (CompletionException e) {
            throw new IllegalStateException("Cannot load the companion roster from the world database", e.getCause());
        }
        CompanionRegistry loaded = new CompanionRegistry(database, worldId);
        Map<UUID, Entry> read = new HashMap<>();
        for (RosterBook.Row row : stored.rows()) {
            read.put(UUID.fromString(row.companion()), entry(row));
        }
        loaded.entries = Map.copyOf(read);
        Map<UUID, Map<String, String>> picked = new HashMap<>();
        stored.options().forEach((companion, byOption) -> picked.put(UUID.fromString(companion), Map.copyOf(byOption)));
        loaded.options = Map.copyOf(picked);
        return loaded;
    }

    public static CompanionRegistry get(MinecraftServer server) {
        Loaded loaded = current;
        if (loaded == null || loaded.server() != server) {
            throw new IllegalStateException("The companion roster is not loaded for this server");
        }
        return loaded.registry();
    }

    /**
     * 这个世界的身份证——新世界第一次读名册时随机生成并存进库里。
     *
     * <p>客户端的同伴数据({@code config/numen/companions/}) 是一个跨存档共用的目录,
     * 所以"这只同伴不在名册上"必须先问清楚"名册是哪个世界的"。没有这个 id,换一个
     * 存档进去就会把上一个存档的同伴全判成已遣散——那是会毁数据的。
     *
     * <p>随机 UUID 而不是存档名:存档名会重名、会改名,服务器地址会变。
     */
    public String worldId() {
        return worldId;
    }

    /**
     * Add or update a companion's catalog entry. 和已有的那条相等就什么也不改、什么也不写:一次什么都没改变的改动不算改动
     * (换槽时重复记下同一件活、对账时落点没变的刷新,都不该排一次库写)。
     */
    public void put(UUID companionUuid, Entry entry) {
        if (entry.equals(entries.get(companionUuid))) {
            return;
        }
        Map<UUID, Entry> next = new HashMap<>(entries);
        next.put(companionUuid, entry);
        entries = Map.copyOf(next);
        WorldDatabase.keep(database, "saving the roster entry of companion " + companionUuid,
                tx -> RosterBook.put(tx, row(companionUuid, entry)));
    }

    public Entry find(UUID companionUuid) {
        return entries.get(companionUuid);
    }

    public void remove(UUID companionUuid) {
        if (dismissed(companionUuid)) {
            WorldDatabase.keep(database, "removing the roster entry of companion " + companionUuid,
                    tx -> RosterBook.remove(tx, companionUuid.toString()));
        }
    }

    /**
     * 这只同伴被遣散了:她不再留在内存里的名册上(真有她才返回 true)。库里她的那一行由遣散的那个事务一起删
     * ({@link com.dwinovo.numen.api.database.Forgetting}),这里不另写一次。
     */
    public boolean dismissed(UUID companionUuid) {
        if (!entries.containsKey(companionUuid)) {
            return false;
        }
        Map<UUID, Entry> next = new HashMap<>(entries);
        next.remove(companionUuid);
        entries = Map.copyOf(next);
        Map<UUID, Map<String, String>> nextOptions = new HashMap<>(options);
        nextOptions.remove(companionUuid);
        options = Map.copyOf(nextOptions);
        return true;
    }

    /** 她这项设置主人选的是哪一项;没选过是 null(默认值由 {@link CompanionOptions} 给)。 */
    public String optionOf(UUID companionUuid, String optionId) {
        Map<String, String> picked = options.get(companionUuid);
        return picked == null ? null : picked.get(optionId);
    }

    /** 记下主人给她选的一项;和已有的相同就什么也不改、什么也不写。 */
    public void setOption(UUID companionUuid, String optionId, String choiceId) {
        if (choiceId.equals(optionOf(companionUuid, optionId))) {
            return;
        }
        Map<String, String> byOption = new HashMap<>(options.getOrDefault(companionUuid, Map.of()));
        byOption.put(optionId, choiceId);
        Map<UUID, Map<String, String>> next = new HashMap<>(options);
        next.put(companionUuid, Map.copyOf(byOption));
        options = Map.copyOf(next);
        WorldDatabase.keep(database, "saving the setting " + optionId + " of companion " + companionUuid,
                tx -> RosterBook.setOption(tx, companionUuid.toString(), optionId, choiceId));
    }

    /** Every companion that exists, whoever owns it. */
    public List<UUID> all() {
        return new ArrayList<>(entries.keySet());
    }

    /** Every companion owned by {@code ownerUuid} (UUID + entry). */
    public List<Map.Entry<UUID, Entry>> ownedBy(UUID ownerUuid) {
        List<Map.Entry<UUID, Entry>> out = new ArrayList<>();
        for (Map.Entry<UUID, Entry> e : entries.entrySet()) {
            if (e.getValue().owner().equals(ownerUuid)) out.add(e);
        }
        return out;
    }

    /** 记下她被留在外面(服务器请出去的理由随名册落库,主人下次上线还说得出)。 */
    public void markOutside(UUID uuid, Outside outside) {
        Entry e = entries.get(uuid);
        if (e == null) return;
        put(uuid, e.outside(outside));
    }

    /** 主人再召唤了她:不再是留在外面的状态。 */
    public void markReturned(UUID uuid) {
        Entry e = entries.get(uuid);
        if (e == null || !e.outside().isOutside()) return;
        put(uuid, e.outside(Outside.NONE));
    }

    /** 记下主人下令她下线的游戏时间;{@code -1} 是她回到了世界。 */
    public void markLeftAt(UUID uuid, long gameTime) {
        Entry e = entries.get(uuid);
        if (e == null) return;
        put(uuid, e.leftAt(gameTime));
    }

    /** 名册条目在账里的那一行;旧名册的导入({@link RosterLegacy})也用它。 */
    static RosterBook.Row row(UUID companion, Entry e) {
        return new RosterBook.Row(companion.toString(), e.owner().toString(), e.name(), e.dimension().location().toString(),
                e.pos().getX(), e.pos().getY(), e.pos().getZ(), e.skinValue(), e.skinSig(), e.skinRef(),
                e.outside().isOutside() ? Optional.of(e.outside().why().name().toLowerCase(Locale.ROOT)) : Optional.empty(),
                e.outside().reason(), e.leftAt() < 0 ? OptionalLong.empty() : OptionalLong.of(e.leftAt()));
    }

    private static Entry entry(RosterBook.Row row) {
        Outside outside = row.outsideWhy().map(why -> new Outside(whyOf(why), row.outsideReason())).orElse(Outside.NONE);
        return new Entry(row.name(), UUID.fromString(row.owner()),
                ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(row.dimension())),
                new BlockPos(row.x(), row.y(), row.z()), row.skinValue(), row.skinSig(), row.skinRef(),
                outside, row.leftAt().orElse(-1L));
    }

    private static Why whyOf(String name) {
        for (Why why : Why.values()) {
            if (why != Why.NONE && why.name().equalsIgnoreCase(name)) {
                return why;
            }
        }
        throw new IllegalStateException("The roster has an unknown reason for being left outside: " + name);
    }
}
