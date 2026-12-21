package com.dwinovo.numen.api.client.scene;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.agent.llm.PictureGate;
import com.dwinovo.numen.api.agent.provider.Picture;
import com.dwinovo.numen.api.client.platform.ClientServices;
import com.dwinovo.numen.api.platform.services.IBlockMeshing;
import com.dwinovo.numen.api.scene.Scene;
import com.dwinovo.numen.api.scene.SceneCamera;
import com.dwinovo.numen.api.scene.ScenePainter;
import com.dwinovo.numen.api.scene.SceneRequest;
import com.dwinovo.numen.api.scene.Shot;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.blaze3d.ProjectionType;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.SectionBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.util.Util;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.fog.FogRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.DynamicGpuData;
import net.minecraft.client.renderer.GlobalSettingsUniform;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.ProjectionMatrixBuffer;
import net.minecraft.client.renderer.SectionBufferBuilderPack;
import net.minecraft.client.renderer.block.BlockQuadOutput;
import net.minecraft.client.renderer.block.FluidRenderer;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import com.mojang.renderpearl.api.textures.FilterMode;
import net.minecraft.client.renderer.texture.TextureHandle;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.RenderPassLayouts;
import org.lwjgl.system.MemoryUtil;
import net.minecraft.client.renderer.texture.TextureAtlas;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.nio.ByteBuffer;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.function.Function;
import java.util.concurrent.CompletableFuture;

/**
 * 照一份场景在主人的客户端画一张图(body 0015、0016):方块与流体用方块渲染器逐格出网格,方块实体与实体各用自己的渲染器,
 * 画到屏幕外的画布上读回来,交给收图的门({@link PictureGate})编成一张图。不碰区块渲染器,所以与主人装没装 Sodium、Iris、开没开光影无关;全亮,没有天空、天气与昼夜明暗。
 *
 * <p>画的每一步用游戏和加载器自己的那一步:一格方块的模型怎么进层照加载器编区块的写法({@link IBlockMeshing}),方块与流体的缓冲是
 * 游戏编区块的那一种({@link SectionBufferBuilderPack}),方块实体与实体画进游戏自己的缓冲({@code RenderBuffers}:哪些层有专用的
 * 缓冲由游戏与模组登记的那张表定,附魔光这类要两层同时开着的靠它)。
 *
 * <p>分几段,各在各的线程上:{@link #prepare}(客户端线程:解场景、建假世界、还原实体、摆相机、取方块实体的模型数据)→
 * {@link #meshBlocks}(工作线程:方块与流体出网格,只往内存缓冲里写)→ {@link #draw}(客户端线程:画、标代号、读回)→
 * {@link #encode}(工作线程:过收图的门)。
 */
public final class ClientScenePainter implements ScenePainter {

    /** 背景:这一层维度有天光且没有顶,浅蓝;否则深灰。 */
    private static final float[] SKY_BACKGROUND = {0.60f, 0.72f, 0.88f};
    private static final float[] DARK_BACKGROUND = {0.12f, 0.12f, 0.14f};
    /** 透视的近远平面(格)与正交的近远平面;远处够装下最大的盒子(65 格见方的对角不到 120)。 */
    private static final float NEAR_PLANE = 0.05f;
    private static final float FAR_PLANE = 512f;

    /** 第一段交给第二段的:场景、假世界、还原的结果、相机、出方块网格的那一手(带着此刻取好的方块实体模型数据)。 */
    private record Prepared(Scene scene, SceneLevel level, SceneEntities.Result entities, List<String> blockEntitiesNotRebuilt,
                            SceneCamera camera, IBlockMeshing.Mesher mesher, long took) {}

    /**
     * 一个区段里一个区块层的网格。顶点里的位置是区段内的(游戏的地形着色器把区段原点加上去),所以网格按区段一份一份出;
     * 数据拷出了出网格用的缓冲,缓冲可以接着出下一份。
     */
    private record Part(BlockPos origin, ChunkSectionLayer layer, ByteBuffer vertices, ByteBuffer indices,
                        MeshData.DrawState state) {

        void close() {
            MemoryUtil.memFree(vertices);
            if (indices != null) {
                MemoryUtil.memFree(indices);
            }
        }
    }

    /** 第二段出的网格:每个区段每个有内容的区块层一份,还没画出来;画完(或画失败)由第三段放掉。 */
    private record Meshed(List<Part> parts, long took) {

        /**
         * 画这一层并放掉它的网格;这一层没有内容就什么也不画。与游戏画区块层同一套:这一层自己的管线、方块图集与光照贴图,
         * 画进 {@code target};每个区段带着自己的原点(区段信息),相机的位置在全局设置里。
         */
        void draw(ChunkSectionLayer layer, TextureTarget target) {
            List<Part> ofLayer = parts.stream().filter(part -> part.layer() == layer).toList();
            if (ofLayer.isEmpty()) {
                return;
            }
            GpuDevice device = RenderSystem.getDevice();
            RenderSystem.AutoStorageIndexBuffer sequential = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS);
            sequential.requestIndexCount(ofLayer.stream().mapToInt(part -> part.state().indexCount()).max().getAsInt());
            sequential.resizeToRequestedIndexCount();
            TextureHandle blocks = Minecraft.getInstance().getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS);
            int formatBytes = BindGroupLayouts.TERRAIN_VERTEX_TEXEL_FORMAT.blockSize();
            DynamicGpuData.ChunkSectionInfo[] infos = new DynamicGpuData.ChunkSectionInfo[ofLayer.size()];
            List<GpuBuffer> vertexBuffers = new ArrayList<>();
            List<GpuBuffer> indexBuffers = new ArrayList<>();
            try {
                for (int i = 0; i < infos.length; i++) {
                    Part part = ofLayer.get(i);
                    // 区段的网格是:每面的数据,接着是这些面用到的四边形;两段各以一个纹素为单位
                    long faces = part.state().indexCount() / 6;
                    int bakedStart = (int) (faces * layer.vertexBufferFaceSize() / formatBytes);
                    infos[i] = new DynamicGpuData.ChunkSectionInfo(part.origin().getX(), part.origin().getY(),
                            part.origin().getZ(), 1f, 0, bakedStart);
                    vertexBuffers.add(device.createBuffer(() -> "numen look vertices", GpuBuffer.USAGE_UNIFORM_TEXEL_BUFFER,
                            part.vertices()));
                    indexBuffers.add(part.indices() == null ? null
                            : device.createBuffer(() -> "numen look indices", GpuBuffer.USAGE_INDEX, part.indices()));
                }
                // 网格里的位置在区段内:模型视图是此刻栈顶的旋转,相机在全局设置里
                GpuBufferSlice terrain = RenderSystem.getDynamicUniforms().writeTerrainTransform(
                        RenderSystem.getModelViewMatrixCopy(), blocks.textureView().getWidth(0), blocks.textureView().getHeight(0));
                GpuBufferSlice[] sections = RenderSystem.getDynamicUniforms().writeChunkSections(infos);
                try (RenderPass pass = device.createCommandEncoder().createRenderPass(
                        () -> "numen " + layer.label(), RenderPassLayouts.COLOR_DEPTH, target.getColorTextureView(),
                        Optional.empty(), target.getDepthTextureView(), OptionalDouble.empty())) {
                    RenderSystem.bindDefaultUniforms(pass);
                    RenderPipeline pipeline = layer.pipeline(false, false, false, false, null, false);
                    pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline, pass.activeSubpass()));
                    pass.setUniform("TerrainUniform", terrain);
                    pass.setUniform("Sampler0", blocks.textureView(), blocks.sampler());
                    pass.setUniform("Sampler2", Minecraft.getInstance().gameRenderer.lightmap(),
                            RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
                    for (int i = 0; i < infos.length; i++) {
                        Part part = ofLayer.get(i);
                        pass.setUniform("TerrainVertexBuffer", vertexBuffers.get(i));
                        pass.setUniform("ChunkSection", sections[i]);
                        if (indexBuffers.get(i) == null) {
                            pass.setIndexBuffer(sequential.getBuffer(), sequential.type());
                        } else {
                            pass.setIndexBuffer(indexBuffers.get(i), part.state().indexType());
                        }
                        pass.drawIndexed(part.state().indexCount(), 1, 0, 0, 0);
                    }
                }
            } finally {
                // 命令还没执行完,缓冲等栅栏过了再放
                vertexBuffers.forEach(buffer -> RenderSystem.queueFencedTask(buffer::close));
                indexBuffers.stream().filter(java.util.Objects::nonNull)
                        .forEach(buffer -> RenderSystem.queueFencedTask(buffer::close));
                parts.removeAll(ofLayer);
                ofLayer.forEach(Part::close);
            }
        }

        void close() {
            parts.forEach(Part::close);
            parts.clear();
        }
    }

    /** 第三段出的:读回的画面,和回执要的几张表。 */
    private record Drawn(NativeImage image, SceneLabels.Marks marks,
                         List<String> entitiesNotDrawn, List<String> blockEntitiesNotDrawn, long meshTook, long took) {}

    @Override
    public CompletableFuture<Shot> paint(String encodedScene, SceneRequest request) {
        Minecraft game = Minecraft.getInstance();
        return CompletableFuture.supplyAsync(() -> prepare(game, encodedScene, request), game)
                .thenCompose(prepared -> CompletableFuture
                        .supplyAsync(() -> meshBlocks(prepared), Util.backgroundExecutor())
                        .thenCompose(meshed -> CompletableFuture.supplyAsync(() -> draw(game, prepared, meshed), game))
                        .thenCompose(read -> read)
                        .thenCompose(drawn -> CompletableFuture
                                .supplyAsync(() -> encode(prepared, drawn), Util.backgroundExecutor())));
    }

    // ---- 第一段:客户端线程。场景变成假世界里的方块实体与实体,相机摆好 ----

    private static Prepared prepare(Minecraft game, String encodedScene, SceneRequest request) {
        long start = System.nanoTime();
        ClientPacketListener connection = game.getConnection();
        if (connection == null) {
            throw new IllegalStateException("the game is not connected to a world");
        }
        Scene scene = Scene.decode(encodedScene, connection.registryAccess());
        SceneLevel level = new SceneLevel(scene, connection);
        List<String> blockEntitiesNotRebuilt = level.restoreBlockEntities();
        SceneEntities.Result entities = SceneEntities.restore(level, scene, connection);
        SceneCamera camera = SceneCamera.of(request.view(), request.range(), scene.her(), otherCentre(scene, entities));
        IBlockMeshing.Mesher mesher = ClientServices.BLOCK_MESHING.prepare(
                new ModelBlockRenderer(game.options.ambientOcclusion().get(), true, game.getBlockColors()),
                game.getModelManager().getBlockStateModelSet(), level, level.blockEntities());
        return new Prepared(scene, level, entities, blockEntitiesNotRebuilt, camera, mesher, System.nanoTime() - start);
    }

    /** 图的中心要放在她以外的什么上:一格的中心,或那只实体还原出来的包围盒中心;看她自己是空。 */
    private static Optional<Vec3> otherCentre(Scene scene, SceneEntities.Result entities) {
        return switch (scene.focus()) {
            case Scene.Focus.None none -> Optional.empty();
            case Scene.Focus.OnCell cell -> Optional.of(Vec3.atCenterOf(cell.pos()));
            case Scene.Focus.OnEntity target -> {
                if (target.entityId() == scene.her().entityId()) {
                    yield Optional.empty();
                }
                for (SceneEntities.Restored one : entities.restored()) {
                    if (one.entity().getId() == target.entityId()) {
                        yield Optional.of(one.entity().getBoundingBox().getCenter());
                    }
                }
                throw new IllegalStateException("the entity to look at could not be drawn here ("
                        + String.join(", ", entities.failed()) + "), so there is nothing to centre the picture on");
            }
        };
    }

    // ---- 第二段:工作线程。方块与流体出网格 ----

    /**
     * 盒子里每一格方块用方块渲染器出网格,流体用流体渲染器。顶点里的位置是区段内的,所以一个区段一个区段地出:写进游戏区块编译
     * 用的 {@link SectionBufferBuilderPack}(每个区块层一块缓冲,用到哪层才开哪层),每层出成一份网格拷走,缓冲接着出下一个区段。
     * 半透明层按区段内相机的位置排好;各区段的半透明网格画的时候由远到近。只往内存里写,不碰 GL(原版自己也是在工作线程上这样
     * 出区块网格的)。
     */
    private static Meshed meshBlocks(Prepared prepared) {
        long start = System.nanoTime();
        Scene scene = prepared.scene();
        SceneLevel level = prepared.level();
        Vec3 camera = prepared.camera().position();
        List<Part> parts = new ArrayList<>();
        try (SectionBufferBuilderPack pack = new SectionBufferBuilderPack()) {
            Minecraft game = Minecraft.getInstance();
            FluidRenderer fluids = new FluidRenderer(game.getModelManager().getFluidStateModelSet());
            boolean cutoutLeaves = game.options.cutoutLeaves().get();
            BlockPos min = scene.min();
            BlockPos max = min.offset(scene.sizeX() - 1, scene.sizeY() - 1, scene.sizeZ() - 1);
            BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
            for (int sectionY = min.getY() >> 4; sectionY <= max.getY() >> 4; sectionY++) {
                for (int sectionZ = min.getZ() >> 4; sectionZ <= max.getZ() >> 4; sectionZ++) {
                    for (int sectionX = min.getX() >> 4; sectionX <= max.getX() >> 4; sectionX++) {
                        BlockPos origin = new BlockPos(sectionX << 4, sectionY << 4, sectionZ << 4);
                        Map<ChunkSectionLayer, SectionBufferBuilder> builders = new EnumMap<>(ChunkSectionLayer.class);
                        Function<ChunkSectionLayer, SectionBufferBuilder> layerOf = layer -> builders.computeIfAbsent(layer,
                                key -> new SectionBufferBuilder(pack.buffer(key), PrimitiveTopology.QUADS, key));
                        BlockQuadOutput quadOutput = (x, y, z, quad, instance) ->
                                layerOf.apply(quad.materialInfo().layer()).addQuad(x, y, z, quad, instance);
                        BlockQuadOutput opaqueQuadOutput = (x, y, z, quad, instance) ->
                                layerOf.apply(ChunkSectionLayer.SOLID).addQuad(x, y, z, quad, instance);
                        FluidRenderer.Output fluidOutput = (layer, x, y, z, quad, color, brightness, lightCoords) ->
                                layerOf.apply(layer).addFluidQuad(x, y, z, quad, color, brightness, lightCoords);
                        for (int y = Math.max(min.getY(), origin.getY()); y <= Math.min(max.getY(), origin.getY() + 15); y++) {
                            for (int z = Math.max(min.getZ(), origin.getZ()); z <= Math.min(max.getZ(), origin.getZ() + 15); z++) {
                                for (int x = Math.max(min.getX(), origin.getX()); x <= Math.min(max.getX(), origin.getX() + 15); x++) {
                                    at.set(x, y, z);
                                    BlockState state = level.getBlockState(at);
                                    if (state.isAir()) {
                                        continue;
                                    }
                                    FluidState fluid = state.getFluidState();
                                    if (!fluid.isEmpty()) {
                                        fluids.tesselate(level, at, fluidOutput, state, fluid);
                                    }
                                    if (state.getRenderShape() == RenderShape.MODEL) {
                                        prepared.mesher().mesh(state, at, x & 15, y & 15, z & 15,
                                                ModelBlockRenderer.forceOpaque(cutoutLeaves, state) ? opaqueQuadOutput : quadOutput);
                                    }
                                }
                            }
                        }
                        Vector3f cameraInSection = new Vector3f((float) (camera.x - origin.getX()),
                                (float) (camera.y - origin.getY()), (float) (camera.z - origin.getZ()));
                        for (Map.Entry<ChunkSectionLayer, SectionBufferBuilder> one : builders.entrySet()) {
                            MeshData mesh = one.getValue().build();
                            if (mesh == null) {
                                continue;
                            }
                            try (mesh) {
                                if (one.getKey() == ChunkSectionLayer.TRANSLUCENT) {
                                    mesh.sortQuads(pack.buffer(ChunkSectionLayer.TRANSLUCENT),
                                            VertexSorting.byDistance(cameraInSection), ChunkSectionLayer.TRANSLUCENT);
                                }
                                parts.add(copyOf(origin, one.getKey(), mesh));
                            }
                        }
                    }
                }
            }
            // 半透明的区段由远到近:区段中心到相机
            parts.sort(Comparator.comparingDouble((Part part) -> -part.origin().offset(8, 8, 8).distToCenterSqr(camera)));
            return new Meshed(parts, System.nanoTime() - start);
        } catch (Throwable failed) {
            parts.forEach(Part::close);
            throw failed;
        }
    }

    /** 把一份网格的数据拷出出网格用的缓冲,让缓冲可以接着出下一份。 */
    private static Part copyOf(BlockPos origin, ChunkSectionLayer layer, MeshData mesh) {
        ByteBuffer vertices = MemoryUtil.memAlloc(mesh.vertexBuffer().remaining());
        vertices.put(mesh.vertexBuffer().duplicate()).flip();
        ByteBuffer indices = null;
        if (mesh.indexBuffer() != null) {
            indices = MemoryUtil.memAlloc(mesh.indexBuffer().remaining());
            indices.put(mesh.indexBuffer().duplicate()).flip();
        }
        return new Part(origin, layer, vertices, indices, mesh.drawState());
    }

    // ---- 第三段:客户端线程。画、标代号、读回 ----

    /** 手摆的相机:渲染分发器要一个 {@link Camera}。 */
    private static final class PlacedCamera extends Camera {

        PlacedCamera(SceneCamera camera) {
            setRotation(camera.yaw(), camera.pitch());
            setPosition(camera.position());
        }
    }

    /**
     * 画到一张新的画布上并读回。画不透明的方块层,再画方块实体与实体(各用自己的渲染器,画进游戏自己的缓冲,亮度全满,一个一个画,
     * 抛异常的跳过并记下),当场把游戏的缓冲收掉,最后画半透明层,标上代号,发出读回。动过的全局状态(投影、模型视图栈、输出画布、
     * 两个渲染分发器、{@code hideGui})都在 {@code finally} 里还原成主画面的;自己的缓冲当场放掉。读回由显卡排着队做,
     * 像素到手时这一段才算完,画布留到那时再放。
     */
    private static CompletableFuture<Drawn> draw(Minecraft game, Prepared prepared, Meshed meshed) {
        try {
            return drawWith(game, prepared, meshed);
        } finally {
            meshed.close();
        }
    }

    private static CompletableFuture<Drawn> drawWith(Minecraft game, Prepared prepared, Meshed meshed) {
        long start = System.nanoTime();
        SceneCamera view = prepared.camera();
        SceneLevel level = prepared.level();
        PlacedCamera camera = new PlacedCamera(view);
        Vec3 position = view.position();
        BlockEntityRenderDispatcher blockEntityDispatcher = game.getBlockEntityRenderDispatcher();
        EntityRenderDispatcher entityDispatcher = game.getEntityRenderDispatcher();
        SubmitNodeStorage collector = new SubmitNodeStorage();
        CameraRenderState cameraState = new CameraRenderState();
        cameraState.initialized = true;
        cameraState.pos = position;
        cameraState.blockPos = BlockPos.containing(position);
        cameraState.orientation = new Quaternionf(camera.rotation());

        TextureTarget target = new TextureTarget("numen_look", view.width(), view.height(), GpuFormat.RGBA8_UNORM, GpuFormat.D32_FLOAT);
        float[] background = hasOpenSky(prepared.scene().dimensionType().value()) ? SKY_BACKGROUND : DARK_BACKGROUND;
        RenderSystem.getDevice().createCommandEncoder().clearColorAndDepthTextures(target.getColorTexture(),
                new Vector4f(background[0], background[1], background[2], 1f), target.getDepthTexture(),
                RenderSystem.DEFAULT_DEPTH_CLEAR_VALUE);
        RenderSystem.backupProjectionMatrix();
        Matrix4f projection = projection(view, false);
        ProjectionMatrixBuffer projectionBuffer = new ProjectionMatrixBuffer("numen_look");
        RenderSystem.setProjectionMatrix(projectionBuffer.getBuffer(projection(view, true)), projectionType(view));
        Matrix4fStack modelView = RenderSystem.getModelViewStack();
        modelView.pushMatrix();
        modelView.identity();
        Matrix4f rotation = new Matrix4f().rotation(camera.rotation().conjugate(new Quaternionf()));
        modelView.mul(rotation);
        // 地形着色器用全局设置里的相机位置把区段原点变成相机相对的:得是这张图的相机,不能用主画面的
        GpuBuffer mainGlobals = RenderSystem.getGlobalSettingsUniform();
        GlobalSettingsUniform globals = new GlobalSettingsUniform();
        globals.update(view.width(), view.height(), game.options.glintStrength().get(), 0L, 0f, 0, position,
                false);
        GpuBufferSlice mainLights = RenderSystem.getShaderLights();
        GpuBufferSlice mainFog = RenderSystem.getShaderFog();
        Lighting lighting = game.gameRenderer.lighting();
        lighting.updateLevel(level.cardinalLightType());
        lighting.setupFor(Lighting.Entry.LEVEL);
        FogRenderer noFog = new FogRenderer();
        RenderSystem.setShaderFog(noFog.getBuffer(FogRenderer.FogMode.NONE));
        boolean hideGui = game.gui.hud.isHidden();
        List<String> entitiesNotDrawn = new ArrayList<>(prepared.entities().failed());
        List<String> blockEntitiesNotDrawn = new ArrayList<>(prepared.blockEntitiesNotRebuilt());
        boolean readingBack = false;
        try {
            for (ChunkSectionLayer layer : ChunkSectionLayer.values()) {
                if (layer != ChunkSectionLayer.TRANSLUCENT) {
                    meshed.draw(layer, target);
                }
            }
            PoseStack pose = new PoseStack();
            List<SceneEntities.Restored> drawn;
            try {
                drawBlockEntities(level, blockEntityDispatcher, camera, cameraState, position, pose, collector, blockEntitiesNotDrawn);
                // 原版与多数模组据 hideGui 不画名字牌、血条;代号由我们自己标
                setHudHidden(game, true);
                drawn = drawEntities(entityDispatcher, camera, cameraState, view, position, pose, collector,
                        prepared.entities().restored(), entitiesNotDrawn);
                setHudHidden(game, hideGui);
            } finally {
                // 提交的东西此刻画在我们的画布上
                try (FeatureRenderDispatcher.PreparedFrame frame = game.gameRenderer.featureRenderDispatcher().prepareFrame(collector);
                     RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                             () -> "numen look features", RenderPassLayouts.COLOR_DEPTH, target.getColorTextureView(),
                             Optional.empty(), target.getDepthTextureView(), OptionalDouble.empty())) {
                    RenderSystem.bindDefaultUniforms(pass);
                    FeatureRenderDispatcher.renderAllFeatures(pass, frame);
                }
            }
            meshed.draw(ChunkSectionLayer.TRANSLUCENT, target);
            SceneLabels.Marks marks = SceneLabels.mark(game, target, projection, rotation, view, level, drawn);
            // 读回排在显卡那头,像素到手是之后某一帧的事:画布留到那时再放
            CompletableFuture<NativeImage> read = new CompletableFuture<>();
            Screenshot.takeScreenshot(target, read::complete);
            readingBack = true;
            long meshTook = meshed.took();
            return read.whenComplete((image, failed) -> target.destroyBuffers())
                    .thenApply(image -> new Drawn(image, marks, entitiesNotDrawn, blockEntitiesNotDrawn, meshTook,
                            System.nanoTime() - start));
        } finally {
            setHudHidden(game, hideGui);
            entityDispatcher.prepare(game.gameRenderer.mainCamera(), game.crosshairPickEntity);
            blockEntityDispatcher.prepare(game.gameRenderer.mainCamera().position());
            modelView.popMatrix();
            RenderSystem.restoreProjectionMatrix();
            projectionBuffer.close();
            RenderSystem.setGlobalSettingsUniform(mainGlobals);
            globals.close();
            RenderSystem.setShaderFog(mainFog);
            noFog.close();
            RenderSystem.setShaderLights(mainLights);
            if (!readingBack) {
                target.destroyBuffers();
            }
        }
    }

    /** 这一层维度有天光、没有顶(主世界那样):背景用天的颜色。 */
    private static boolean hasOpenSky(DimensionType type) {
        return type.hasSkyLight() && !type.hasCeiling();
    }

    /** 游戏里隐藏界面的开关只有翻转一个口:此刻不是要的状态才翻。 */
    private static void setHudHidden(Minecraft game, boolean hidden) {
        if (game.gui.hud.isHidden() != hidden) {
            game.gui.hud.toggle();
        }
    }

    /**
     * 这张图的投影。{@code forGpu} 为真时是交给显卡的那一份:游戏的深度是反的(近处为 1,清成 0),近远平面对调,
     * 深度范围按设备是 0..1 还是 -1..1;为假时是常规写法,只用来把世界里的点投到像素(标代号)。
     */
    private static Matrix4f projection(SceneCamera view, boolean forGpu) {
        float aspect = view.width() / (float) view.height();
        float near = forGpu ? FAR_PLANE : NEAR_PLANE;
        float far = forGpu ? NEAR_PLANE : FAR_PLANE;
        boolean zeroToOne = forGpu && RenderSystem.getDevice().getDeviceInfo().isZZeroToOne();
        return switch (view.projection()) {
            case SceneCamera.Projection.Perspective perspective ->
                    new Matrix4f().setPerspective((float) Math.toRadians(perspective.fovDegrees()), aspect, near, far, zeroToOne);
            case SceneCamera.Projection.Orthographic orthographic -> {
                float halfWidth = orthographic.halfWidth();
                float halfHeight = halfWidth / aspect;
                yield new Matrix4f().setOrtho(-halfWidth, halfWidth, -halfHeight, halfHeight, near, far, zeroToOne);
            }
        };
    }

    private static ProjectionType projectionType(SceneCamera view) {
        return switch (view.projection()) {
            case SceneCamera.Projection.Perspective perspective -> ProjectionType.PERSPECTIVE;
            case SceneCamera.Projection.Orthographic orthographic -> ProjectionType.ORTHOGRAPHIC;
        };
    }

    /**
     * 方块实体交给游戏自己的那个入口画:这一只此刻画不画(渲染器的 shouldRender,离相机太远的它自己不画)、用多亮的光,
     * 都由它定;假世界里处处是 15 的光,它算出来就是全亮。哪一个抛了异常就跳过它、记一行 warn、计入没画出来。
     */
    private static void drawBlockEntities(SceneLevel level, BlockEntityRenderDispatcher dispatcher, Camera camera,
                                          CameraRenderState cameraState, Vec3 position, PoseStack pose,
                                          SubmitNodeCollector collector, List<String> notDrawn) {
        dispatcher.prepare(camera.position());
        for (BlockEntity blockEntity : level.blockEntities()) {
            BlockPos at = blockEntity.getBlockPos();
            pose.pushPose();
            pose.translate(at.getX() - position.x, at.getY() - position.y, at.getZ() - position.z);
            try {
                // 入口要的 isGloballyRendered 必须与渲染器自己的答案一致,否则它认为不是这一批的而不画
                var renderer = dispatcher.getRenderer(blockEntity);
                var state = renderer == null ? null
                        : dispatcher.tryExtractRenderState(blockEntity, 1f, null, renderer.shouldRenderOffScreen());
                if (state != null) {
                    dispatcher.submit(state, pose, collector, cameraState);
                }
            } catch (Throwable broken) {
                String kind = BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(blockEntity.getType()).toString();
                Constants.LOG.warn("[numen-look] block entity {} at {} could not be drawn and is left out", kind,
                        at.toShortString(), broken);
                notDrawn.add(kind);
            } finally {
                pose.popPose();
            }
        }
    }

    /**
     * 实体各用自己的渲染器画(不画影子);她自己只在相机要画她时画。哪一只抛了异常就跳过它、记一行 warn、计入没画出来。
     *
     * @return 画出来了的实体
     */
    private static List<SceneEntities.Restored> drawEntities(EntityRenderDispatcher dispatcher, Camera camera,
                                                             CameraRenderState cameraState, SceneCamera view, Vec3 position,
                                                             PoseStack pose, SubmitNodeCollector collector,
                                                             List<SceneEntities.Restored> restored, List<String> notDrawn) {
        dispatcher.prepare(camera, null);
        List<SceneEntities.Restored> drawn = new ArrayList<>();
        for (SceneEntities.Restored one : restored) {
            if (one.you() && !view.showsHer()) {
                continue;
            }
            Entity entity = one.entity();
            try {
                EntityRenderState state = dispatcher.extractEntity(entity, 1f);
                state.lightCoords = LightCoordsUtil.FULL_BRIGHT;
                state.shadowPieces.clear();
                dispatcher.submit(state, cameraState, entity.getX() - position.x, entity.getY() - position.y,
                        entity.getZ() - position.z, pose, collector);
                drawn.add(one);
            } catch (Throwable broken) {
                String kind = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString();
                Constants.LOG.warn("[numen-look] entity {} ({}) could not be drawn and is left out", one.id(), kind,
                        broken);
                notDrawn.add(kind);
            }
        }
        return drawn;
    }

    // ---- 第四段:工作线程。读回的像素交给收图的门编码,只编这一次 ----

    private static Shot encode(Prepared prepared, Drawn drawn) {
        long start = System.nanoTime();
        BufferedImage pixels;
        try (NativeImage image = drawn.image()) {
            pixels = pixels(image);
        }
        PictureGate.Admission admission = PictureGate.encode(pixels);
        if (admission instanceof PictureGate.Admission.Refused refused) {
            throw new IllegalStateException(refused.why());
        }
        Picture picture = ((PictureGate.Admission.Admitted) admission).picture();
        Scene scene = prepared.scene();
        SceneCamera camera = prepared.camera();
        Constants.LOG.info("[numen-look] box {}x{}x{}, camera looking {}: scene {} ms, blocks {} ms, drawing {} ms, encoding {} ms, {} bytes {}",
                scene.sizeX(), scene.sizeY(), scene.sizeZ(), camera.facing(), prepared.took() / 1_000_000,
                drawn.meshTook() / 1_000_000, drawn.took() / 1_000_000, (System.nanoTime() - start) / 1_000_000,
                picture.data().length, picture.mediaType());
        return new Shot(picture, camera.facing(), scene.sizeX(), scene.sizeY(), scene.sizeZ(),
                drawn.marks().labelled(), drawn.marks().unlabelled(), drawn.marks().hidden(), drawn.entitiesNotDrawn(), drawn.blockEntitiesNotDrawn(), scene.omitted(), scene.partlyUnloaded());
    }

    /** 读回的 ARGB 像素转成 Java 的 RGB 图。 */
    private static BufferedImage pixels(NativeImage image) {
        int width = image.getWidth();
        int height = image.getHeight();
        BufferedImage rgb = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                rgb.setRGB(x, y, image.getPixel(x, y) & 0xFFFFFF);
            }
        }
        return rgb;
    }
}
