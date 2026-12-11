package com.dwinovo.numen.api.database;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * 有数据库以前,Numen 存在游戏存档数据({@code SavedData})里的那些文件:主世界的 {@code <存档>/dimensions/minecraft/overworld/data/numen/<名字>.dat}
 * (26.1 的存档数据名是 {@code Identifier},文件落在维度目录下的 {@code data/<命名空间>/<路径>.dat};Numen 的名字是 {@code numen:<名字>}),
 * 外面是原版的包装——整个文件是一段 gzip 的 NBT,存的内容在 {@code data} 一项里。
 * 数据库在世界与存档数据加载之前就开了,各部件把旧数据带进库的那一步迁移得直接从磁盘读,这里是读法的唯一一处:
 * 按名字找文件、按名字前缀列文件、读出里面存的那段 NBT。旧文件读后原样留着,从不写、不删。
 *
 * <p>线程:任何线程。
 */
public final class LegacySavedData {

    private static final String DATA_DIR = "data";
    private static final String SUFFIX = ".dat";
    /** Numen 的存档数据都在这个命名空间下;调用方说的名字带着同样的前缀({@code numen_companions} 即 {@code numen:companions})。 */
    private static final String NAMESPACE = "numen";
    private static final String NAME_PREFIX = NAMESPACE + "_";
    /** 原版包装里存内容的那一项。 */
    private static final String PAYLOAD = "data";

    private final Path dir;

    /** @param dir 主世界存档数据的目录(主世界维度目录下的 {@code data}) */
    public LegacySavedData(Path dir) {
        this.dir = dir;
    }

    public static LegacySavedData of(MinecraftServer server) {
        return new LegacySavedData(DimensionType.getStorageFolder(Level.OVERWORLD, server.getWorldPath(LevelResource.ROOT)).resolve(DATA_DIR));
    }

    /** 名字为 {@code name}({@code numen_} 开头)的存档数据的文件;文件不一定在。 */
    public Path file(String name) {
        if (!name.startsWith(NAME_PREFIX)) {
            throw new IllegalArgumentException("Saved data names start with " + NAME_PREFIX + ": " + name);
        }
        return dir.resolve(NAMESPACE).resolve(name.substring(NAME_PREFIX.length()) + SUFFIX);
    }

    /** 名字以 {@code prefix} 开头的存档数据的名字(不带 {@code .dat}),按字典序;目录不在就是空表。 */
    public List<String> names(String prefix) {
        Path numen = dir.resolve(NAMESPACE);
        if (!Files.isDirectory(numen)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(numen)) {
            return files.map(file -> file.getFileName().toString())
                    .filter(file -> file.endsWith(SUFFIX))
                    .map(file -> NAME_PREFIX + file.substring(0, file.length() - SUFFIX.length()))
                    .filter(name -> name.startsWith(prefix))
                    .sorted()
                    .toList();
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot list the saved data in " + numen, e);
        }
    }

    /**
     * 读出这份存档数据存的那段 NBT(原版包装里的 {@code data} 一项);没有这个文件是空(新世界、或这位主人从没存过)。
     * 文件在但读不通抛 {@link UncheckedIOException}。不跑原版的数据升级:Numen 自己写的这些内容与原版的数据版本无关。
     */
    public Optional<CompoundTag> read(String name) {
        Path file = file(name);
        if (!Files.isRegularFile(file)) {
            return Optional.empty();
        }
        try {
            return Optional.of(NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap()).getCompoundOrEmpty(PAYLOAD));
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read the saved data " + file, e);
        }
    }
}
