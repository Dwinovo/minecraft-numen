package com.dwinovo.numen.api.client.scene;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.client.platform.ClientServices;
import com.dwinovo.numen.api.scene.Scene;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMaps;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.particles.ExplosionParticleInfo;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.AbortableIterationConsumer;
import net.minecraft.util.Mth;
import net.minecraft.util.random.WeightedList;
import net.minecraft.world.Difficulty;
import net.minecraft.world.TickRateManager;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.item.alchemy.PotionBrewing;
import net.minecraft.world.item.crafting.RecipeAccess;
import net.minecraft.world.attribute.EnvironmentAttributeSystem;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.block.entity.FuelValues;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkSource;
import net.minecraft.world.level.chunk.EmptyLevelChunk;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.level.entity.LevelEntityGetter;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.ticks.BlackholeTickAccess;
import net.minecraft.world.ticks.LevelTickAccess;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * 只装一份 {@link Scene} 的假世界(body 0015):方块与群系是场景里的,方块实体与实体是照场景在这里重建的,光全亮。
 * 方块渲染器、方块实体与实体的渲染器问"旁边是什么"问到的是这一盒,不是主人身边的真世界。
 *
 * <p>它不是 {@code ClientLevel}:再造一个 {@code ClientLevel} 会让别的模组以为换了世界。它也不 tick、不放进任何世界的实体存储,
 * 用完就丢。客户端一侧({@code isClientSide} 为真),只在客户端线程与画图的工作线程上读。
 */
final class SceneLevel extends Level {

    private final Scene scene;
    private final ClientPacketListener connection;
    private final DimensionType.CardinalLightType cardinalLight;
    private final EnvironmentAttributeSystem environmentAttributes;
    private final Long2ObjectOpenHashMap<BlockEntity> blockEntities = new Long2ObjectOpenHashMap<>();
    /** 场景里还原出来的实体,网络编号到实体;只有这些答得到。 */
    private final Map<Integer, Entity> entities = new LinkedHashMap<>();
    private final Scoreboard scoreboard = new Scoreboard();
    private final TickRateManager tickRateManager = new TickRateManager();
    private final SceneChunks chunks = new SceneChunks(this);

    SceneLevel(Scene scene, ClientPacketListener connection) {
        super(new ClientLevel.ClientLevelData(Difficulty.PEACEFUL, false, false), scene.dimension(),
                connection.registryAccess(), scene.dimensionType(), true, false, 0L, 1000000);
        this.scene = scene;
        this.connection = connection;
        this.cardinalLight = scene.dimensionType().value().cardinalLightType();
        this.environmentAttributes = EnvironmentAttributeSystem.builder().addDefaultLayers(this).build();
    }

    /** 假世界没有世界边界:默认的那一个大到够不着。 */
    private final WorldBorder worldBorder = new WorldBorder();

    @Override
    public WorldBorder getWorldBorder() {
        return worldBorder;
    }

    // ---- 方块与流体 ----

    @Override
    public BlockState getBlockState(BlockPos pos) {
        return scene.blockAt(pos);
    }

    @Override
    public FluidState getFluidState(BlockPos pos) {
        return getBlockState(pos).getFluidState();
    }

    // ---- 方块实体 ----

    /**
     * 盒子里每一格方块状态带方块实体的都建一个并放进这个世界;场景里带了更新数据的再读进去。原版客户端也是这样:区块包只带数据,
     * 方块实体是客户端自己按方块状态建的({@code LevelChunk#replaceWithPacketData})。
     *
     * @return 建不出来或读不进数据、被跳过的方块实体,每个写它的类型 id
     */
    List<String> restoreBlockEntities() {
        Map<Long, CompoundTag> updates = new LinkedHashMap<>();
        for (Scene.BlockEntry entry : scene.blockEntities()) {
            updates.put(entry.pos().asLong(), entry.tag());
        }
        List<String> failed = new ArrayList<>();
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int y = 0; y < scene.sizeY(); y++) {
            for (int z = 0; z < scene.sizeZ(); z++) {
                for (int x = 0; x < scene.sizeX(); x++) {
                    at.set(scene.min().getX() + x, scene.min().getY() + y, scene.min().getZ() + z);
                    BlockState state = scene.blockAt(at);
                    if (!state.hasBlockEntity()) {
                        continue;
                    }
                    BlockPos pos = at.immutable();
                    String kind = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
                    try {
                        BlockEntity blockEntity = ((EntityBlock) state.getBlock()).newBlockEntity(pos, state);
                        if (blockEntity == null) {
                            continue;
                        }
                        blockEntity.setLevel(this);
                        CompoundTag update = updates.get(pos.asLong());
                        if (update != null) {
                            ClientServices.BLOCK_ENTITY_UPDATE_TAG.apply(blockEntity, update, registryAccess());
                        }
                        blockEntities.put(pos.asLong(), blockEntity);
                    } catch (Throwable broken) {
                        Constants.LOG.warn("[numen-look] block entity of {} at {} could not be rebuilt and is left out",
                                kind, pos.toShortString(), broken);
                        failed.add(kind);
                    }
                }
            }
        }
        return failed;
    }

    /** {@link #restoreBlockEntities} 重建出来的全部方块实体。 */
    Collection<BlockEntity> blockEntities() {
        return blockEntities.values();
    }

    @Nullable
    @Override
    public BlockEntity getBlockEntity(BlockPos pos) {
        return blockEntities.get(pos.asLong());
    }

    // ---- 实体 ----

    void addEntity(Entity entity) {
        entities.put(entity.getId(), entity);
    }

    void removeEntity(Entity entity) {
        entities.remove(entity.getId());
    }

    @Nullable
    @Override
    public Entity getEntity(int id) {
        return entities.get(id);
    }

    @Override
    protected LevelEntityGetter<Entity> getEntities() {
        return new LevelEntityGetter<>() {
            @Nullable
            @Override
            public Entity get(int id) {
                return entities.get(id);
            }

            @Nullable
            @Override
            public Entity get(UUID uuid) {
                for (Entity entity : entities.values()) {
                    if (entity.getUUID().equals(uuid)) {
                        return entity;
                    }
                }
                return null;
            }

            @Override
            public Iterable<Entity> getAll() {
                return entities.values();
            }

            @Override
            public <U extends Entity> void get(EntityTypeTest<Entity, U> test, AbortableIterationConsumer<U> consumer) {
                for (Entity entity : entities.values()) {
                    U match = test.tryCast(entity);
                    if (match != null && consumer.accept(match).shouldAbort()) {
                        return;
                    }
                }
            }

            @Override
            public void get(AABB area, Consumer<Entity> consumer) {
                for (Entity entity : entities.values()) {
                    if (entity.getBoundingBox().intersects(area)) {
                        consumer.accept(entity);
                    }
                }
            }

            @Override
            public <U extends Entity> void get(EntityTypeTest<Entity, U> test, AABB area, AbortableIterationConsumer<U> consumer) {
                for (Entity entity : entities.values()) {
                    U match = test.tryCast(entity);
                    if (match != null && entity.getBoundingBox().intersects(area) && consumer.accept(match).shouldAbort()) {
                        return;
                    }
                }
            }
        };
    }

    // NeoForge 给 Level 加了一个抽象方法(龙的分身部件),它的返回类型是 NeoForge 的类;别的加载器上它是没人调的普通方法。
    // 原始类型的返回值两边都合法,所以不写 @Override、不引 NeoForge 的类。场景里没有龙的分身部件。
    @SuppressWarnings("rawtypes")
    public Collection dragonParts() {
        return List.of();
    }

    @Override
    public List<? extends Player> players() {
        List<Player> players = new ArrayList<>();
        for (Entity entity : entities.values()) {
            if (entity instanceof Player player) {
                players.add(player);
            }
        }
        return players;
    }

    // ---- 光与颜色:全亮,群系取场景里每一列的 ----

    /** 照 {@code ClientLevel#getShade} 写,"恒定环境光"(下界那种)取自这一层维度类型的方向光种类。 */
    @Override
    public float getShade(Direction direction, boolean shade) {
        boolean constantAmbient = cardinalLight == DimensionType.CardinalLightType.NETHER;
        if (!shade) {
            return constantAmbient ? 0.9F : 1.0F;
        }
        return switch (direction) {
            case DOWN -> constantAmbient ? 0.9F : 0.5F;
            case UP -> constantAmbient ? 0.9F : 1.0F;
            case NORTH, SOUTH -> 0.8F;
            case WEST, EAST -> 0.6F;
        };
    }

    /** 这一层维度的方向光种类(下界那种是恒定环境光):画实体时的灯光要跟它一致。 */
    DimensionType.CardinalLightType cardinalLightType() {
        return cardinalLight;
    }

    @Override
    public EnvironmentAttributeSystem environmentAttributes() {
        return environmentAttributes;
    }

    @Override
    public int getBrightness(LightLayer layer, BlockPos pos) {
        return 15;
    }

    @Override
    public int getRawBrightness(BlockPos pos, int darken) {
        return 15;
    }

    @Override
    public boolean canSeeSky(BlockPos pos) {
        return true;
    }

    /** 场景不带海平面;取原版主世界的 63,渲染器只拿它判断水下的天光,而这里的光本来就全亮。 */
    @Override
    public int getSeaLevel() {
        return 63;
    }

    @Override
    public int getBlockTint(BlockPos pos, ColorResolver resolver) {
        return resolver.getColor(biomeOfColumn(pos.getX(), pos.getZ()).value(), pos.getX(), pos.getZ());
    }

    @Override
    public Holder<Biome> getUncachedNoiseBiome(int quartX, int quartY, int quartZ) {
        return biomeOfColumn(quartX << 2, quartZ << 2);
    }

    /** 这一列的群系;列在盒子外夹到边上。 */
    private Holder<Biome> biomeOfColumn(int x, int z) {
        int column = Mth.clamp(z - scene.min().getZ(), 0, scene.sizeZ() - 1) * scene.sizeX()
                + Mth.clamp(x - scene.min().getX(), 0, scene.sizeX() - 1);
        return scene.biomes().get(scene.columns()[column]);
    }

    @Override
    public LevelLightEngine getLightEngine() {
        return chunks.getLightEngine();
    }

    // ---- 其余:这是一张画,不发声、不发事件、不 tick,各答一个让调用方安心的空 ----

    @Override
    public ChunkSource getChunkSource() {
        return chunks;
    }

    /**
     * 场景是一盒数据,不是一片区块;按区块来问的调用方(原版取实体的渲染状态时按区块读脚下的方块)拿到的是 {@link SceneChunk},
     * 读到的仍是这一盒。问到哪一列才建哪一列。
     */
    private static final class SceneChunks extends ChunkSource {

        private final SceneLevel level;
        private final Long2ObjectMap<LevelChunk> chunks = Long2ObjectMaps.synchronize(new Long2ObjectOpenHashMap<>());
        private LevelLightEngine lightEngine;

        SceneChunks(SceneLevel level) {
            this.level = level;
        }

        @Nullable
        @Override
        public ChunkAccess getChunk(int x, int z, ChunkStatus status, boolean load) {
            return chunks.computeIfAbsent(ChunkPos.asLong(x, z), packed -> new SceneChunk(level, new ChunkPos(x, z)));
        }

        @Override
        public void tick(BooleanSupplier hasTimeLeft, boolean tickChunks) {
        }

        @Override
        public String gatherStats() {
            return "scene";
        }

        @Override
        public int getLoadedChunksCount() {
            return chunks.size();
        }

        /** 光引擎没有任何数据(亮度的读都被世界直接答了 15),要用时才建。 */
        @Override
        public LevelLightEngine getLightEngine() {
            if (lightEngine == null) {
                lightEngine = new LevelLightEngine(this, true, true);
            }
            return lightEngine;
        }

        @Override
        public BlockGetter getLevel() {
            return level;
        }
    }

    /** 场景里的一列区块:自己不存东西,方块、流体、方块实体、群系都去问这个假世界;不能改。 */
    private static final class SceneChunk extends EmptyLevelChunk {

        private final SceneLevel scene;

        SceneChunk(SceneLevel scene, ChunkPos pos) {
            super(scene, pos, scene.biomeOfColumn(pos.getMinBlockX(), pos.getMinBlockZ()));
            this.scene = scene;
        }

        @Override
        public BlockState getBlockState(BlockPos pos) {
            return scene.getBlockState(pos);
        }

        @Override
        public FluidState getFluidState(BlockPos pos) {
            return scene.getFluidState(pos);
        }

        @Override
        public FluidState getFluidState(int x, int y, int z) {
            return scene.getFluidState(new BlockPos(x, y, z));
        }

        @Nullable
        @Override
        public BlockEntity getBlockEntity(BlockPos pos, LevelChunk.EntityCreationType creation) {
            return scene.getBlockEntity(pos);
        }

        @Override
        public Holder<Biome> getNoiseBiome(int quartX, int quartY, int quartZ) {
            return scene.getUncachedNoiseBiome(quartX, quartY, quartZ);
        }

        @Override
        public boolean isEmpty() {
            return false;
        }

        @Override
        public boolean isYSpaceEmpty(int minY, int maxY) {
            return false;
        }
    }

    @Override
    public RegistryAccess registryAccess() {
        return connection.registryAccess();
    }

    @Override
    public FeatureFlagSet enabledFeatures() {
        return connection.enabledFeatures();
    }

    @Override
    public RecipeAccess recipeAccess() {
        return connection.recipes();
    }

    @Override
    public FuelValues fuelValues() {
        return connection.fuelValues();
    }

    @Override
    public PotionBrewing potionBrewing() {
        return connection.potionBrewing();
    }

    @Override
    public Scoreboard getScoreboard() {
        return scoreboard;
    }

    @Override
    public TickRateManager tickRateManager() {
        return tickRateManager;
    }

    @Override
    public LevelTickAccess<Block> getBlockTicks() {
        return BlackholeTickAccess.emptyLevelList();
    }

    @Override
    public LevelTickAccess<Fluid> getFluidTicks() {
        return BlackholeTickAccess.emptyLevelList();
    }

    @Override
    public void sendBlockUpdated(BlockPos pos, BlockState oldState, BlockState newState, int flags) {
    }

    @Override
    public void playSeededSound(@Nullable Entity player, double x, double y, double z, Holder<SoundEvent> sound,
                                SoundSource source, float volume, float pitch, long seed) {
    }

    @Override
    public void playSeededSound(@Nullable Entity player, Entity entity, Holder<SoundEvent> sound, SoundSource source,
                                float volume, float pitch, long seed) {
    }

    @Override
    public void levelEvent(@Nullable Entity player, int type, BlockPos pos, int data) {
    }

    @Override
    public void gameEvent(Holder<GameEvent> event, Vec3 position, GameEvent.Context context) {
    }

    @Override
    public void explode(@Nullable Entity source, @Nullable DamageSource damageSource, @Nullable ExplosionDamageCalculator calculator,
                        double x, double y, double z, float radius, boolean fire, Level.ExplosionInteraction interaction,
                        ParticleOptions smallParticle, ParticleOptions largeParticle,
                        WeightedList<ExplosionParticleInfo> blockParticles, Holder<SoundEvent> sound) {
    }

    @Override
    public void destroyBlockProgress(int breakerId, BlockPos pos, int progress) {
    }

    @Override
    public void setRespawnData(net.minecraft.world.level.storage.LevelData.RespawnData data) {
        levelData.setSpawn(data);
    }

    @Override
    public net.minecraft.world.level.storage.LevelData.RespawnData getRespawnData() {
        return levelData.getRespawnData();
    }

    @Override
    public String gatherChunkSourceStats() {
        return chunks.gatherStats();
    }

    @Nullable
    @Override
    public MapItemSavedData getMapData(MapId id) {
        return null;
    }

    // NeoForge 给 Level 加了四个抽象方法(可变的昼夜速度);别的加载器上它们是没人调的普通方法,所以不写 @Override。
    // 这里没有昼夜在走:速度记 -1 就是原版的一刻一刻。

    public void setDayTimeFraction(float fraction) {
    }

    public float getDayTimeFraction() {
        return 0f;
    }

    public float getDayTimePerTick() {
        return -1f;
    }

    public void setDayTimePerTick(float perTick) {
    }
}
