package com.dwinovo.numen.plugins.minecraft;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.function.Function;
import java.util.function.Supplier;

import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.DimensionDataStorage;

/** 主世界共享存档。仅在确实没有文件时新建，故障对象由原版缓存到本次世界卸载。 */
public final class SavedDataAccess {
    private SavedDataAccess() {}

    public static <T extends SavedData> T getOrCreate(DimensionDataStorage storage, String name, Path file,
                                                       Function<CompoundTag, T> load, Supplier<T> create,
                                                       Supplier<T> unreadable) {
        T existing = storage.get(data -> {
            // 原版 getCompound("data") 会把缺字段、错类型和合法的空复合标签都变成空标签。
            // 只在首次加载遇到这种歧义时复核外层，正常非空存档和缓存命中不重复读盘。
            if (data.isEmpty()) {
                try {
                    int version = SharedConstants.getCurrentVersion().getDataVersion().getVersion();
                    CompoundTag root = storage.readTagFromDisk(name, version);
                    if (!(root.get("data") instanceof CompoundTag payload) || !payload.isEmpty()) {
                        return unreadable.get();
                    }
                } catch (IOException | RuntimeException e) {
                    return unreadable.get();
                }
            }
            return load.apply(data);
        }, name);
        if (existing != null) {
            return existing;
        }
        // 读取异常也会让原版返回 null，不能据此把已有档案当成新档案。
        T result = Files.notExists(file, LinkOption.NOFOLLOW_LINKS) ? create.get() : unreadable.get();
        storage.set(name, result);
        return result;
    }
}
