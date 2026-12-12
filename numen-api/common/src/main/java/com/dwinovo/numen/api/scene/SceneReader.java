package com.dwinovo.numen.api.scene;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.platform.Services;
import com.dwinovo.numen.api.sdk.EntityLabel;
import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.UpdateInterval;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 把服务端世界里一个盒子读成 {@link Scene}。在服务端主线程上做,要快:方块按区块段读,整段是空气的跳过,不逐格问 {@code Level};
 * 只看已经加载的区块,不为它加载或生成任何东西。
 */
final class SceneReader {

    private SceneReader() {}

    /**
     * 以 {@code center} 为心、水平与竖直半径都是 {@code range} 的盒子,竖直夹在这一层世界的建造高度里;整个盒子都在高度之外是空。
     */
    static Optional<BoundingBox> box(ServerLevel level, BlockPos center, int range) {
        int minY = Math.max(level.getMinY(), center.getY() - range);
        int maxY = Math.min(level.getMaxY(), center.getY() + range);
        if (minY > maxY) {
            return Optional.empty();
        }
        return Optional.of(new BoundingBox(center.getX() - range, minY, center.getZ() - range,
                center.getX() + range, maxY, center.getZ() + range));
    }

    /**
     * 读这个盒子。
     *
     * @param viewer 实体带哪些包、看不看得见都按他:原版会发给他的才带
     * @param her    谁在看
     * @param center 实体按离它的远近取
     */
    static Scene read(ServerLevel level, ServerPlayer viewer, NumenPlayer her, BoundingBox box, BlockPos center,
                      Scene.Focus focus) {
        int sizeX = box.getXSpan();
        int sizeY = box.getYSpan();
        int sizeZ = box.getZSpan();
        int[] cells = new int[sizeX * sizeY * sizeZ];
        int[] columns = new int[sizeX * sizeZ];
        BlockState air = Blocks.AIR.defaultBlockState();
        List<BlockState> blocks = new ArrayList<>(List.of(air));
        Reference2IntOpenHashMap<BlockState> blockIndex = new Reference2IntOpenHashMap<>();
        blockIndex.defaultReturnValue(-1);
        blockIndex.put(air, 0);
        List<Holder<Biome>> biomes = new ArrayList<>();
        Reference2IntOpenHashMap<Holder<Biome>> biomeIndex = new Reference2IntOpenHashMap<>();
        biomeIndex.defaultReturnValue(-1);
        List<Scene.BlockEntry> blockEntities = new ArrayList<>();
        boolean partlyUnloaded = false;
        // 一列的群系取盒子正中那一层的:草与树叶的颜色看的是目标周围,不是盒子顶上或脚下的洞
        int biomeY = center.getY();

        for (int chunkX = box.minX() >> 4; chunkX <= box.maxX() >> 4; chunkX++) {
            for (int chunkZ = box.minZ() >> 4; chunkZ <= box.maxZ() >> 4; chunkZ++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(chunkX, chunkZ);
                if (chunk == null) {
                    partlyUnloaded = true;
                    continue;
                }
                int x0 = Math.max(box.minX(), chunkX << 4);
                int x1 = Math.min(box.maxX(), (chunkX << 4) + 15);
                int z0 = Math.max(box.minZ(), chunkZ << 4);
                int z1 = Math.min(box.maxZ(), (chunkZ << 4) + 15);

                LevelChunkSection[] sections = chunk.getSections();
                for (int i = 0; i < sections.length; i++) {
                    if (sections[i].hasOnlyAir()) {
                        continue;
                    }
                    int sectionMinY = chunk.getSectionYFromSectionIndex(i) << 4;
                    int y0 = Math.max(box.minY(), sectionMinY);
                    int y1 = Math.min(box.maxY(), sectionMinY + 15);
                    for (int y = y0; y <= y1; y++) {
                        for (int z = z0; z <= z1; z++) {
                            for (int x = x0; x <= x1; x++) {
                                BlockState state = sections[i].getBlockState(x & 15, y & 15, z & 15);
                                int index = blockIndex.getInt(state);
                                if (index < 0) {
                                    index = blocks.size();
                                    blockIndex.put(state, index);
                                    blocks.add(state);
                                }
                                cells[((y - box.minY()) * sizeZ + (z - box.minZ())) * sizeX + (x - box.minX())] = index;
                            }
                        }
                    }
                }

                for (int z = z0; z <= z1; z++) {
                    for (int x = x0; x <= x1; x++) {
                        Holder<Biome> biome = chunk.getNoiseBiome(x >> 2, biomeY >> 2, z >> 2);
                        int index = biomeIndex.getInt(biome);
                        if (index < 0) {
                            index = biomes.size();
                            biomeIndex.put(biome, index);
                            biomes.add(biome);
                        }
                        columns[(z - box.minZ()) * sizeX + (x - box.minX())] = index;
                    }
                }

                for (Map.Entry<BlockPos, BlockEntity> entry : chunk.getBlockEntities().entrySet()) {
                    if (box.isInside(entry.getKey())) {
                        var tag = entry.getValue().getUpdateTag(level.registryAccess());
                        if (!tag.isEmpty()) {
                            blockEntities.add(new Scene.BlockEntry(entry.getKey().immutable(), tag));
                        }
                    }
                }
            }
        }

        AABB bounds = new AABB(box.minX(), box.minY(), box.minZ(), box.maxX() + 1, box.maxY() + 1, box.maxZ() + 1);
        Vec3 middle = Vec3.atCenterOf(center);
        List<Entity> seen = level.getEntities((Entity) null, bounds, entity -> !entity.isRemoved() && entity.broadcastToPlayer(viewer));
        seen.sort(Comparator.comparingDouble(entity -> entity.distanceToSqr(middle)));
        List<Scene.Entity> entities = new ArrayList<>();
        for (Entity entity : seen.subList(0, Math.min(seen.size(), Scene.MAX_ENTITIES))) {
            entities.add(entry(level, viewer, entity));
        }

        Vec3 eyes = her.getEyePosition();
        return new Scene(level.dimension(), level.dimensionTypeRegistration(), new BlockPos(box.minX(), box.minY(), box.minZ()), sizeX, sizeY, sizeZ,
                blocks, cells, biomes, columns, blockEntities, entities, seen.size() - entities.size(),
                new Scene.Viewpoint(her.getId(), eyes.x, eyes.y, eyes.z, her.getYRot(), her.getXRot()), focus,
                partlyUnloaded);
    }

    /** 取包用的追踪器不发给任何人:它的同步口什么也不做。 */
    private static final ServerEntity.Synchronizer NO_SYNC = new ServerEntity.Synchronizer() {
        @Override
        public void sendToTrackingPlayers(Packet<? super ClientGamePacketListener> packet) { }

        @Override
        public void sendToTrackingPlayersAndSelf(Packet<? super ClientGamePacketListener> packet) { }

        @Override
        public void sendToTrackingPlayersFiltered(Packet<? super ClientGamePacketListener> packet,
                                                  java.util.function.Predicate<ServerPlayer> filter) { }
    };

    /**
     * 一只实体:代号、名字,和原版它进入 {@code viewer} 视野时发的包里带的那几种。原版发这些包用的 {@code ServerEntity} 是追踪器的,
     * 这里临时造一个只拿来取包:它的构造只读实体此刻的样子,取包不发给任何人。
     */
    private static Scene.Entity entry(ServerLevel level, ServerPlayer viewer, Entity entity) {
        ServerEntity pairing = new ServerEntity(level, entity,
                entity.getType().hasUpdateInterval() ? UpdateInterval.periodic(entity.getType().updateInterval()) : UpdateInterval.NEVER,
                entity.getType().trackDeltas(), NO_SYNC);
        List<Packet<? super ClientGamePacketListener>> packets = new ArrayList<>();
        Services.pairing().send(pairing, viewer, packet -> {
            if (Scene.carried(packet) && packets.size() < Scene.MAX_PACKETS) {
                packets.add(packet);
            }
        });
        return new Scene.Entity(EntityLabel.of(entity), EntityLabel.name(entity), packets);
    }
}
