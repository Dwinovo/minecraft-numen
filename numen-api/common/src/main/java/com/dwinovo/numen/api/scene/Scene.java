package com.dwinovo.numen.api.scene;

import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.IdMap;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundAddPlayerPacket;
import net.minecraft.network.protocol.game.ClientboundRotateHeadPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundSetEquipmentPacket;
import net.minecraft.network.protocol.game.ClientboundSetPassengersPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateAttributesPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.dimension.DimensionType;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.function.Function;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.Inflater;
import java.util.zip.InflaterInputStream;

/**
 * 她想看的那一块世界的数据:以一点为中心的一个盒子里每一格的方块状态、每一列的群系、方块实体、实体,加上谁在看、看什么。
 * 服务端打成它({@link SceneReader}),主人的客户端照它在一个假世界里摆出来再画图(body 0015);两端只经 {@link #encode}、{@link #decode}
 * 这一对来回。
 *
 * <p>方块与实体带的是原版平时发给客户端的那些:方块实体的更新数据({@code BlockEntity#getUpdateTag},不是整份存档 NBT),
 * 实体"进入你的视野"时发的包。盒子里没加载的区块按空气给,{@code partlyUnloaded} 记着有这回事。
 *
 * @param dimensionType  这一层世界的维度类型:客户端建假世界要它(主人可能不在这一层),和原版登录包带维度类型是同一个理由
 * @param min            盒子的最小角
 * @param sizeX         盒子三边的格数
 * @param blocks         方块状态的调色板,下标 0 是空气
 * @param cells          每一格的下标(进 {@code blocks}),按 y、z、x 的顺序排,x 变得最快
 * @param biomes         群系的调色板
 * @param columns        每一列的群系下标(进 {@code biomes}),按 z、x 的顺序排,x 变得最快
 * @param blockEntities  有更新数据的方块实体,没有数据的不带
 * @param entities       盒子里原版会发给主人的实体,离中心近的在前;太多时只带最近的 {@link #MAX_ENTITIES} 只
 * @param omitted        没带的实体有几只
 * @param partlyUnloaded 盒子里有没加载的区块
 */
public record Scene(ResourceKey<Level> dimension, Holder<DimensionType> dimensionType, BlockPos min, int sizeX, int sizeY, int sizeZ,
                    List<BlockState> blocks, int[] cells, List<Holder<Biome>> biomes, int[] columns,
                    List<BlockEntry> blockEntities, List<Entity> entities, int omitted, Viewpoint her, Focus focus,
                    boolean partlyUnloaded) {

    /**
     * 一份场景至多带多少只实体:一只带的包几十到几百字节,256 只不过几十 KB,比方块的部分小;一张图上再多的实体也看不清,
     * 近处的比远处的要紧,所以按离中心的远近取。
     */
    public static final int MAX_ENTITIES = 256;

    /**
     * 一只实体至多带多少包:原版每种一包,只有乘客会是两包(它驮着谁、它骑着谁各一包),别的模组还可能多发几包同种的;
     * 取包的一头只留前这么多,读到更多的是读错了数据。
     */
    static final int MAX_PACKETS = 16;

    /** 盒子一边至多多少格:{@link SceneRequest#MAX_RANGE} 为心的一边。读到更大的是读错了数据。 */
    private static final int MAX_SIDE = 2 * SceneRequest.MAX_RANGE + 1;

    /** 解压后至多多少字节:最大的盒子(65 格见方)的方块部分不到 2 MiB,实体与方块实体另算,这里留足余地;防的是读到一份对不上的数据。 */
    private static final int MAX_RAW_BYTES = 32 << 20;

    /** 一个有更新数据的方块实体。 */
    public record BlockEntry(BlockPos pos, CompoundTag tag) {}

    /**
     * 一只实体:它的代号与名字(服务端问来的),和原版它进入主人视野时发的包里这一版带的那几种({@link #carried})。
     */
    public record Entity(String id, String name, List<Packet<? super ClientGamePacketListener>> packets) {}

    /** 谁在看:她的实体网络编号、眼睛的位置与朝向(精确的数,眼睛视角的相机用)。 */
    public record Viewpoint(int entityId, double x, double y, double z, float yaw, float pitch) {}

    /** 看什么:没有指定(中心是她自己)、一只实体(它的网络编号)、或一格。 */
    public sealed interface Focus {

        record None() implements Focus {}

        record OnEntity(int entityId) implements Focus {}

        record OnCell(BlockPos pos) implements Focus {}
    }

    /** 这一格的方块状态;不在盒子里是空气。 */
    public BlockState blockAt(BlockPos pos) {
        int x = pos.getX() - min.getX();
        int y = pos.getY() - min.getY();
        int z = pos.getZ() - min.getZ();
        if (x < 0 || y < 0 || z < 0 || x >= sizeX || y >= sizeY || z >= sizeZ) {
            return blocks.get(0);
        }
        return blocks.get(cells[(y * sizeZ + z) * sizeX + x]);
    }

    // ---- 带哪些包 ----

    /** 一种带的包:它的类与它自己的编码。 */
    private record PacketKind<T extends Packet<? super ClientGamePacketListener>>(
            Class<T> type, Function<FriendlyByteBuf, T> reader) {

        void write(FriendlyByteBuf buf, Packet<?> packet) {
            type.cast(packet).write(buf);
        }

        Packet<? super ClientGamePacketListener> read(FriendlyByteBuf buf) {
            return reader.apply(buf);
        }
    }

    /** 这一版带的种类:出场(本版玩家有自己的出场包)、头的朝向、同步数据、装备、属性、乘客。顺序就是写下去的种类字节。 */
    private static final List<PacketKind<?>> KINDS = List.of(
            new PacketKind<>(ClientboundAddEntityPacket.class, ClientboundAddEntityPacket::new),
            new PacketKind<>(ClientboundAddPlayerPacket.class, ClientboundAddPlayerPacket::new),
            new PacketKind<>(ClientboundRotateHeadPacket.class, ClientboundRotateHeadPacket::new),
            new PacketKind<>(ClientboundSetEntityDataPacket.class, ClientboundSetEntityDataPacket::new),
            new PacketKind<>(ClientboundSetEquipmentPacket.class, ClientboundSetEquipmentPacket::new),
            new PacketKind<>(ClientboundUpdateAttributesPacket.class, ClientboundUpdateAttributesPacket::new),
            new PacketKind<>(ClientboundSetPassengersPacket.class, ClientboundSetPassengersPacket::new));

    /** 这一包是不是这一版带的种类。 */
    public static boolean carried(Packet<?> packet) {
        return kindOf(packet) >= 0;
    }

    private static int kindOf(Packet<?> packet) {
        for (int i = 0; i < KINDS.size(); i++) {
            if (KINDS.get(i).type().isInstance(packet)) {
                return i;
            }
        }
        return -1;
    }

    // ---- 编码 ----

    /** 群系在注册表里的编号:写的是编号,两端注册表相同才读得回(原版的包也是这样)。 */
    private static IdMap<Holder<Biome>> biomeIds(RegistryAccess registries) {
        return registries.registryOrThrow(Registries.BIOME).asHolderIdMap();
    }

    private static IdMap<Holder<DimensionType>> dimensionTypeIds(RegistryAccess registries) {
        return registries.registryOrThrow(Registries.DIMENSION_TYPE).asHolderIdMap();
    }

    private static void write(FriendlyByteBuf buf, Scene scene, RegistryAccess registries) {
        buf.writeResourceKey(scene.dimension);
        buf.writeId(dimensionTypeIds(registries), scene.dimensionType);
        buf.writeBlockPos(scene.min);
        buf.writeVarInt(scene.sizeX);
        buf.writeVarInt(scene.sizeY);
        buf.writeVarInt(scene.sizeZ);
        buf.writeVarInt(scene.blocks.size());
        for (BlockState state : scene.blocks) {
            buf.writeVarInt(Block.BLOCK_STATE_REGISTRY.getId(state));
        }
        for (int index : scene.cells) {
            buf.writeVarInt(index);
        }
        buf.writeVarInt(scene.biomes.size());
        for (Holder<Biome> biome : scene.biomes) {
            buf.writeId(biomeIds(registries), biome);
        }
        for (int index : scene.columns) {
            buf.writeVarInt(index);
        }
        buf.writeVarInt(scene.blockEntities.size());
        for (BlockEntry entry : scene.blockEntities) {
            buf.writeBlockPos(entry.pos);
            buf.writeNbt(entry.tag);
        }
        buf.writeVarInt(scene.entities.size());
        for (Entity entity : scene.entities) {
            buf.writeUtf(entity.id);
            buf.writeUtf(entity.name);
            buf.writeVarInt(entity.packets.size());
            for (Packet<? super ClientGamePacketListener> packet : entity.packets) {
                int kind = kindOf(packet);
                buf.writeByte(kind);
                KINDS.get(kind).write(buf, packet);
            }
        }
        buf.writeVarInt(scene.omitted);
        Viewpoint her = scene.her;
        buf.writeVarInt(her.entityId);
        buf.writeDouble(her.x);
        buf.writeDouble(her.y);
        buf.writeDouble(her.z);
        buf.writeFloat(her.yaw);
        buf.writeFloat(her.pitch);
        if (scene.focus instanceof Focus.None) {
            buf.writeByte(0);
        } else if (scene.focus instanceof Focus.OnEntity entity) {
            buf.writeByte(1);
            buf.writeVarInt(entity.entityId);
        } else if (scene.focus instanceof Focus.OnCell cell) {
            buf.writeByte(2);
            buf.writeBlockPos(cell.pos);
        }
        buf.writeBoolean(scene.partlyUnloaded);
    }

    private static Scene read(FriendlyByteBuf buf, RegistryAccess registries) {
        ResourceKey<Level> dimension = buf.readResourceKey(Registries.DIMENSION);
        Holder<DimensionType> dimensionType = buf.readById(dimensionTypeIds(registries));
        BlockPos min = buf.readBlockPos();
        int sizeX = readSize(buf);
        int sizeY = readSize(buf);
        int sizeZ = readSize(buf);
        int cellCount = sizeX * sizeY * sizeZ;
        int blockCount = readCount(buf, cellCount);
        List<BlockState> blocks = new ArrayList<>(blockCount);
        for (int i = 0; i < blockCount; i++) {
            int id = buf.readVarInt();
            BlockState state = Block.BLOCK_STATE_REGISTRY.byId(id);
            if (state == null) {
                throw new DecoderException("the scene has block state " + id + ", which this game does not have");
            }
            blocks.add(state);
        }
        int[] cells = readIndices(buf, cellCount, blockCount);
        int columnCount = sizeX * sizeZ;
        int biomeCount = readCount(buf, columnCount);
        List<Holder<Biome>> biomes = new ArrayList<>(biomeCount);
        for (int i = 0; i < biomeCount; i++) {
            biomes.add(buf.readById(biomeIds(registries)));
        }
        int[] columns = readIndices(buf, columnCount, biomeCount);
        int blockEntityCount = readCount(buf, cellCount);
        List<BlockEntry> blockEntities = new ArrayList<>(blockEntityCount);
        for (int i = 0; i < blockEntityCount; i++) {
            blockEntities.add(new BlockEntry(buf.readBlockPos(), buf.readNbt()));
        }
        int entityCount = readCount(buf, MAX_ENTITIES);
        List<Entity> entities = new ArrayList<>(entityCount);
        for (int i = 0; i < entityCount; i++) {
            String id = buf.readUtf();
            String name = buf.readUtf();
            int packetCount = readCount(buf, MAX_PACKETS);
            List<Packet<? super ClientGamePacketListener>> packets = new ArrayList<>(packetCount);
            for (int p = 0; p < packetCount; p++) {
                int kind = buf.readByte();
                if (kind < 0 || kind >= KINDS.size()) {
                    throw new DecoderException("the scene has a packet of kind " + kind + ", which is not one it carries");
                }
                packets.add(KINDS.get(kind).read(buf));
            }
            entities.add(new Entity(id, name, packets));
        }
        int omitted = buf.readVarInt();
        Viewpoint her = new Viewpoint(buf.readVarInt(), buf.readDouble(), buf.readDouble(), buf.readDouble(),
                buf.readFloat(), buf.readFloat());
        Focus focus = switch (buf.readByte()) {
            case 0 -> new Focus.None();
            case 1 -> new Focus.OnEntity(buf.readVarInt());
            case 2 -> new Focus.OnCell(buf.readBlockPos());
            default -> throw new DecoderException("the scene has a focus this game does not know");
        };
        return new Scene(dimension, dimensionType, min, sizeX, sizeY, sizeZ, blocks, cells, biomes, columns, blockEntities, entities,
                omitted, her, focus, buf.readBoolean());
    }

    private static int readSize(FriendlyByteBuf buf) {
        int size = buf.readVarInt();
        if (size < 1 || size > MAX_SIDE) {
            throw new DecoderException("the scene has a box side of " + size + " blocks, outside 1 to " + MAX_SIDE);
        }
        return size;
    }

    /** 一个至多 {@code limit} 的个数。 */
    private static int readCount(FriendlyByteBuf buf, int limit) {
        int count = buf.readVarInt();
        if (count < 0 || count > limit) {
            throw new DecoderException("the scene has a count of " + count + ", outside 0 to " + limit);
        }
        return count;
    }

    /** {@code count} 个下标,每个小于 {@code palette}(调色板的大小)。 */
    private static int[] readIndices(FriendlyByteBuf buf, int count, int palette) {
        int[] indices = new int[count];
        for (int i = 0; i < count; i++) {
            int index = buf.readVarInt();
            if (index < 0 || index >= palette) {
                throw new DecoderException("the scene has an index " + index + " into a palette of " + palette);
            }
            indices[i] = index;
        }
        return indices;
    }

    // ---- 一对:编成字符串、读回来 ----

    /**
     * 编成一个字符串放进座位的答复:字节写法,压缩,base64。压缩取最快的一档:这在服务端主线程上做,方块的部分多是成片的相同下标,
     * 最快的一档就压得很小。
     *
     * @param registries 写群系、实体的包用的注册表(服务器的)
     */
    public static String encode(Scene scene, RegistryAccess registries) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        Deflater deflater = new Deflater(Deflater.BEST_SPEED);
        try {
            write(buf, scene, registries);
            ByteArrayOutputStream packed = new ByteArrayOutputStream(buf.readableBytes() / 4 + 64);
            try (DeflaterOutputStream out = new DeflaterOutputStream(packed, deflater)) {
                buf.readBytes(out, buf.readableBytes());
            }
            return Base64.getEncoder().encodeToString(packed.toByteArray());
        } catch (IOException inMemory) {
            throw new UncheckedIOException(inMemory);
        } finally {
            deflater.end();
            buf.release();
        }
    }

    /**
     * 读回 {@link #encode} 编的字符串。
     *
     * @param registries 读群系、实体的包用的注册表(主人客户端连着的那个世界的)
     * @throws IllegalArgumentException 不是 {@link #encode} 编出来的
     */
    public static Scene decode(String text, RegistryAccess registries) {
        byte[] packed = Base64.getDecoder().decode(text);
        Inflater inflater = new Inflater();
        byte[] raw;
        try (InflaterInputStream in = new InflaterInputStream(new ByteArrayInputStream(packed), inflater)) {
            raw = in.readNBytes(MAX_RAW_BYTES + 1);
        } catch (IOException notCompressed) {
            throw new IllegalArgumentException("the scene is not compressed data", notCompressed);
        } finally {
            inflater.end();
        }
        if (raw.length > MAX_RAW_BYTES) {
            throw new IllegalArgumentException("the scene is over " + MAX_RAW_BYTES + " bytes once unpacked");
        }
        return read(new FriendlyByteBuf(Unpooled.wrappedBuffer(raw)), registries);
    }
}
