package com.dwinovo.numen.plugins.minecraft.protect;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import com.dwinovo.numen.plugins.minecraft.Constants;
import com.dwinovo.numen.plugins.minecraft.SavedDataAccess;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.MapLike;
import com.mojang.serialization.RecordBuilder;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.DimensionDataStorage;
import net.minecraft.world.level.storage.LevelResource;

/** 与原存档的 numen_protected_zones 数据兼容。只在主线程读取和修改。 */
public final class ProtectedZoneRegistry extends SavedData {

    /** 存档内的数据名。 */
    private static final String DATA_NAME = "numen_protected_zones";

    private static final String[] COORD_FIELDS = {
            "min_x", "min_y", "min_z", "max_x", "max_y", "max_z"
    };

    private static <T> MapCodec<T> strictOptionalField(Codec<T> codec, String name, T fallback) {
        return new MapCodec<>() {
            @Override
            public <S> Stream<S> keys(DynamicOps<S> ops) {
                return Stream.of(ops.createString(name));
            }

            @Override
            public <S> DataResult<T> decode(DynamicOps<S> ops, MapLike<S> input) {
                S value = input.get(name);
                if (value == null) {
                    return DataResult.success(fallback);
                }
                return codec.parse(ops, value);
            }

            @Override
            public <S> RecordBuilder<S> encode(T input, DynamicOps<S> ops, RecordBuilder<S> prefix) {
                return prefix.add(name, codec.encodeStart(ops, input));
            }
        };
    }

    private static final Codec<ProtectedZone.Box> BOX_CODEC = RecordCodecBuilder.create(i -> i.group(
            ResourceKey.codec(Registries.DIMENSION).fieldOf("dimension")
                    .forGetter(ProtectedZone.Box::dimension),
            Codec.INT.fieldOf("min_x").forGetter(ProtectedZone.Box::minX),
            Codec.INT.fieldOf("min_y").forGetter(ProtectedZone.Box::minY),
            Codec.INT.fieldOf("min_z").forGetter(ProtectedZone.Box::minZ),
            Codec.INT.fieldOf("max_x").forGetter(ProtectedZone.Box::maxX),
            Codec.INT.fieldOf("max_y").forGetter(ProtectedZone.Box::maxY),
            Codec.INT.fieldOf("max_z").forGetter(ProtectedZone.Box::maxZ),
            strictOptionalField(Codec.BOOL, "strict", false).forGetter(ProtectedZone.Box::strict),
            strictOptionalField(Codec.STRING, "label", "protected").forGetter(ProtectedZone.Box::label)
    ).apply(i, ProtectedZone.Box::new));

    private static final Codec<ProtectedZoneRegistry> CODEC = RecordCodecBuilder.create(i -> i.group(
            BOX_CODEC.listOf().fieldOf("zones")
                    .forGetter(r -> new ArrayList<>(r.boxes))
    ).apply(i, ProtectedZoneRegistry::new));

    private final List<ProtectedZone.Box> boxes = new ArrayList<>();

    /** The saved-data payload could not be decoded. Keep it read-only so a bad load cannot overwrite the original file. */
    private boolean unreadable;
    ProtectedZoneRegistry() {}

    private static ProtectedZoneRegistry unreadableRegistry() {
        ProtectedZoneRegistry broken = new ProtectedZoneRegistry();
        broken.unreadable = true;
        return broken;
    }

    private void checkReadable() {
        if (unreadable) throw new IllegalStateException("Invalid numen_protected_zones data");
    }

    private ProtectedZoneRegistry(List<ProtectedZone.Box> loaded) {
        boxes.addAll(loaded);
    }

    // 1.20.1 predates SavedData.Factory; use get/set and fail closed when the existing .dat file cannot be read.
    public static ProtectedZoneRegistry get(MinecraftServer server) {
        Path dataFile = server.getWorldPath(LevelResource.ROOT).resolve("data").resolve(DATA_NAME + ".dat");
        ProtectedZoneRegistry registry = getOrCreate(server.overworld().getDataStorage(), dataFile);
        registry.checkReadable();
        return registry;
    }

    static ProtectedZoneRegistry getOrCreate(DimensionDataStorage storage, Path dataFile) {
        return SavedDataAccess.getOrCreate(storage, DATA_NAME, dataFile,
                ProtectedZoneRegistry::load, ProtectedZoneRegistry::new, () -> {
                    Constants.LOG.error("[numen-protect] Existing numen_protected_zones data could not be read; locking protected areas read-only");
                    return unreadableRegistry();
                });
    }

    // ==================== 冻结快照(worker 线程唯一入口)====================

    /**
     * 该维度的保护区快照。这是成本模型唯一看得见的东西 —— 它是一次性的、
     * 只读的,不含任何活世界读取,worker 线程可安全使用。
     */
    public ProtectedZone.Snapshot snapshotFor(ResourceKey<Level> dimension) {
        checkReadable();
        return ProtectedZone.snapshotFor(boxes, dimension);
    }

    // ==================== 增删查 ====================

    /** 当前全部盒子(只读视图,按加入顺序)。 */
    public List<ProtectedZone.Box> all() {
        checkReadable();
        return List.copyOf(boxes);
    }

    public boolean isEmpty() {
        checkReadable();
        return boxes.isEmpty();
    }

    /**
     * 加一个盒子。
     *
     * @return 加进去的盒子;已到 {@link ProtectedZone#MAX_ZONES} 上限则 null
     */
    public ProtectedZone.Box add(ProtectedZone.Box box) {
        checkReadable();
        // 工具重试或主人重复确认同一区域,不应耗尽保护区名额。
        int existing = boxes.indexOf(box);
        if (existing >= 0) {
            return boxes.get(existing);
        }
        if (boxes.size() >= ProtectedZone.MAX_ZONES) {
            return null;
        }
        boxes.add(box);
        setDirty();
        Constants.LOG.info("[numen-protect] added {} in {}",
                box, box.dimension().location());
        return box;
    }

    /**
     * 删掉覆盖 {@code pos} 的盒子。
     *
     * @return 删掉的个数
     */
    public int removeAt(ResourceKey<Level> dimension, net.minecraft.core.BlockPos pos) {
        checkReadable();
        int before = boxes.size();
        boxes.removeIf(b -> b.dimension().equals(dimension) && b.covers(pos));
        int removed = before - boxes.size();
        if (removed > 0) {
            setDirty();
            Constants.LOG.info("[numen-protect] removed {} protected areas", removed);
        }
        return removed;
    }

    /** 按序号删(给 {@code /numen protect list} 的编号用)。序号从 1 起。 */
    public boolean removeIndex(int oneBased) {
        checkReadable();
        int i = oneBased - 1;
        if (i < 0 || i >= boxes.size()) {
            return false;
        }
        boxes.remove(i);
        setDirty();
        return true;
    }

    /** 清空。 */
    public int clear() {
        checkReadable();
        int n = boxes.size();
        if (n > 0) {
            boxes.clear();
            setDirty();
        }
        return n;
    }

    // ==================== 落盘 ====================

    @Override
    public CompoundTag save(CompoundTag tag) {
        checkReadable();
        var encoded = CODEC.encodeStart(NbtOps.INSTANCE, this);
        if (encoded.error().isPresent()) {
            throw new IllegalStateException("Could not encode numen_protected_zones data");
        }
        Tag t = encoded.result().orElseThrow(() -> new IllegalStateException("Could not encode numen_protected_zones data"));
        if (!(t instanceof CompoundTag c)) {
            throw new IllegalStateException("Could not encode numen_protected_zones data");
        }
        tag.merge(c);
        return tag;
    }

    private static boolean hasValidNbtTypes(CompoundTag tag) {
        if (tag.getTagType("zones") != Tag.TAG_LIST) {
            return false;
        }
        Tag rawZones = tag.get("zones");
        if (!(rawZones instanceof ListTag zonesTag)) {
            return false;
        }
        if (!zonesTag.isEmpty() && zonesTag.getElementType() != Tag.TAG_COMPOUND) {
            return false;
        }
        for (int i = 0; i < zonesTag.size(); i++) {
            if (!(zonesTag.get(i) instanceof CompoundTag entry)) {
                return false;
            }
            if (entry.contains("strict")) {
                if (entry.getTagType("strict") != Tag.TAG_BYTE) {
                    return false;
                }
                byte strict = entry.getByte("strict");
                if (strict != 0 && strict != 1) {
                    return false;
                }
            }
            if (entry.contains("label") && entry.getTagType("label") != Tag.TAG_STRING) {
                return false;
            }
            if (entry.contains("dimension") && entry.getTagType("dimension") != Tag.TAG_STRING) {
                return false;
            }
            for (String field : COORD_FIELDS) {
                if (entry.contains(field) && !isIntCoordTag(entry.getTagType(field))) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean isIntCoordTag(byte type) {
        return type == Tag.TAG_BYTE || type == Tag.TAG_SHORT || type == Tag.TAG_INT;
    }

    // 包内可见:持久化是这个类的全部价值,得让单测够得着。
    static ProtectedZoneRegistry load(CompoundTag tag) {
        if (tag.isEmpty()) {
            return new ProtectedZoneRegistry();
        }
        if (!hasValidNbtTypes(tag)) {
            Constants.LOG.error("[numen-protect] Could not decode numen_protected_zones data: unexpected NBT field type");
            return unreadableRegistry();
        }
        // 原版存档加载器会吞掉解析异常并按新世界处理。保留只读的故障状态，禁止覆盖旧数据。
        var parsed = CODEC.parse(NbtOps.INSTANCE, tag);
        if (parsed.error().isPresent()) {
            Constants.LOG.error("[numen-protect] Could not decode numen_protected_zones data");
            return unreadableRegistry();
        }
        return parsed.result().orElseGet(() -> {
            Constants.LOG.error("[numen-protect] Could not decode numen_protected_zones data: empty result");
            return unreadableRegistry();
        });
    }
}
