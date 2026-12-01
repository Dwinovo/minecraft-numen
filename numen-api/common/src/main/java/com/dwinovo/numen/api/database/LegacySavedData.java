package com.dwinovo.numen.api.database;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * 数据库之前存在世界存档 {@code data/} 目录里的 {@code SavedData} 文件({@code <名字>.dat}):迁移步骤要读它们,而数据库在各个世界加载之前就开了,
 * 拿不到游戏里加载好的那一份,所以直接从磁盘读。本类只管找到文件、读出它的 NBT;怎么解码归导入它的那一方。
 */
public final class LegacySavedData {

    private static final String EXTENSION = ".dat";

    private LegacySavedData() {}

    /** 主世界存的 SavedData 所在的目录。 */
    public static Path dataFolder(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve("data");
    }

    /** 名叫 {@code name} 的 SavedData 里存的那一份 NBT;没有这个文件是空。读不了(文件坏了)抛出。 */
    public static Optional<CompoundTag> read(Path dataFolder, String name) {
        Path file = dataFolder.resolve(name + EXTENSION);
        if (!Files.isRegularFile(file)) {
            return Optional.empty();
        }
        try {
            return Optional.of(NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap()).getCompound("data"));
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read the saved data " + file, e);
        }
    }

    /** 名字以 {@code prefix} 开头的 SavedData 的名字(不带扩展名),按字母序。 */
    public static List<String> names(Path dataFolder, String prefix) {
        if (!Files.isDirectory(dataFolder)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(dataFolder)) {
            return files.map(file -> file.getFileName().toString())
                    .filter(name -> name.startsWith(prefix) && name.endsWith(EXTENSION))
                    .map(name -> name.substring(0, name.length() - EXTENSION.length()))
                    .sorted().toList();
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot list the saved data in " + dataFolder, e);
        }
    }
}
