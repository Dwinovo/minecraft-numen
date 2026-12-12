package com.dwinovo.numen.api.client.scene;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.client.platform.ClientServices;
import com.dwinovo.numen.api.platform.services.IBlockMeshing;
import com.dwinovo.numen.api.scene.Scene;
import com.dwinovo.numen.api.scene.SceneCamera;
import com.dwinovo.numen.api.scene.ScenePainter;
import com.dwinovo.numen.api.scene.SceneRequest;
import com.dwinovo.numen.api.scene.Shot;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.pipeline.IndexType;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.blaze3d.ProjectionType;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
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
import net.minecraft.client.renderer.block.BlockAndTintGetter;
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
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.lwjgl.stb.STBIWriteCallback;
import org.lwjgl.stb.STBImageWrite;
import org.lwjgl.system.MemoryUtil;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.function.Function;
import java.util.concurrent.CompletableFuture;

/**
 * 照一份场景在主人的客户端画一张图(body 0015、0016):方块与流体用方块渲染器逐格出网格,方块实体与实体各用自己的渲染器,
 * 画到屏幕外的画布上读回来编成 JPEG。不碰区块渲染器,所以与主人装没装 Sodium、Iris、开没开光影无关;全亮,没有天空、天气与昼夜明暗。
 *
 * <p>画的每一步用游戏和加载器自己的那一步:一格方块的模型怎么进层照加载器编区块的写法({@link IBlockMeshing}),方块与流体的缓冲是
 * 游戏编区块的那一种({@link SectionBufferBuilderPack}),方块实体与实体画进游戏自己的缓冲({@code RenderBuffers}:哪些层有专用的
 * 缓冲由游戏与模组登记的那张表定,附魔光这类要两层同时开着的靠它)。
 *
 * <p>分几段,各在各的线程上:{@link #prepare}(客户端线程:解场景、建假世界、还原实体、摆相机、取方块实体的模型数据)→
 * {@link #meshBlocks}(工作线程:方块与流体出网格,只往内存缓冲里写)→ {@link #draw}(客户端线程:画、标代号、读回)→
 * {@link #encode}(工作线程:编 JPEG)。
 */
public final class ClientScenePainter implements ScenePainter {

    /** 背景:这一层维度有天光且没有顶,浅蓝;否则深灰。 */
    private static final float[] SKY_BACKGROUND = {0.60f, 0.72f, 0.88f};
    private static final float[] DARK_BACKGROUND = {0.12f, 0.12f, 0.14f};
    /** 透视的近远平面(格)与正交的近远平面;远处够装下最大的盒子(65 格见方的对角不到 120)。 */
    private static final float NEAR_PLANE = 0.05f;
    private static final float FAR_PLANE = 512f;
    /** JPEG 的质量(1 到 100):方块贴图是一格一格的硬边,压得狠了边上起毛,模型认材质靠的就是这些边。 */
    private static final int JPEG_QUALITY = 95;

    /** 第一段交给第二段的:场景、假世界、还原的结果、相机、出方块网格的那一手(带着此刻取好的方块实体模型数据)。 */
    private record Prepared(Scene scene, SceneLevel level, SceneEntities.Result entities, List<String> blockEntitiesNotRebuilt,
                            SceneCamera camera, IBlockMeshing.Mesher mesher, long took) {}

    /** 第二段出的网格:每个有内容的区块层一份,还没画出来;画完(或画失败)由第三段放掉没画的与缓冲。 */
    private record Meshed(SectionBufferBuilderPack pack, Map<ChunkSectionLayer, MeshData> layers, long took) {

        /**
         * 画这一层并放掉它的网格;这一层没有内容就什么也不画。与游戏画区块层同一套:这一层自己的管线、方块图集与光照贴图,
         * 画进 {@code target};网格里的坐标已是相机相对的,所以模型偏移是零。
         */
        void draw(ChunkSectionLayer layer, TextureTarget target) {
            MeshData mesh = layers.remove(layer);
            if (mesh == null) {
                return;
            }
            try (mesh) {
                RenderPipeline pipeline = layer.pipeline(false);
                GpuDevice device = RenderSystem.getDevice();
                GpuBuffer vertices = device.createBuffer(() -> "numen look vertices", GpuBuffer.USAGE_VERTEX, mesh.vertexBuffer());
                GpuBuffer indices;
                IndexType indexType;
                if (mesh.indexBuffer() == null) {
                    RenderSystem.AutoStorageIndexBuffer sequential = RenderSystem.getSequentialBuffer(mesh.drawState().primitiveTopology());
                    indices = sequential.getBuffer(mesh.drawState().indexCount());
                    indexType = sequential.type();
                } else {
                    indices = device.createBuffer(() -> "numen look indices", GpuBuffer.USAGE_INDEX, mesh.indexBuffer());
                    indexType = mesh.drawState().indexType();
                }
                AbstractTexture blocks = Minecraft.getInstance().getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS);
                // 网格里的坐标已是相机相对的:区块原点是零,模型视图是此刻栈顶的旋转
                GpuBufferSlice terrain = RenderSystem.getDynamicUniforms().writeTerrainTransform(
                        RenderSystem.getModelViewMatrixCopy(), blocks.getTextureView().getWidth(0), blocks.getTextureView().getHeight(0));
                GpuBufferSlice section = RenderSystem.getDynamicUniforms().writeChunkSections(
                        new DynamicGpuData.ChunkSectionInfo(0, 0, 0, 1f))[0];
                try (RenderPass pass = device.createCommandEncoder().createRenderPass(
                        () -> "numen " + layer.label(), target.getColorTextureView(), Optional.empty(),
                        target.getDepthTextureView(), OptionalDouble.empty())) {
                    RenderSystem.bindDefaultUniforms(pass);
                    pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline));
                    pass.setUniform("TerrainUniform", terrain);
                    pass.setUniform("Sampler0", blocks.getTextureView(), blocks.getSampler());
                    pass.setUniform("Sampler2", Minecraft.getInstance().gameRenderer.lightmap(),
                            RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
                    pass.setUniform("ChunkSection", section);
                    pass.setVertexBuffer(0, vertices.slice());
                    pass.setIndexBuffer(indices, indexType);
                    pass.drawIndexed(mesh.drawState().indexCount(), 1, 0, 0, 0);
                } finally {
                    // 命令还没执行完,缓冲等栅栏过了再放
                    RenderSystem.queueFencedTask(vertices::close);
                    if (mesh.indexBuffer() != null) {
                        RenderSystem.queueFencedTask(indices::close);
                    }
                }
            }
        }

        void close() {
            layers.values().forEach(MeshData::close);
            pack.close();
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
     * 盒子里每一格方块用方块渲染器出网格,流体用流体渲染器;坐标都减去相机位置,和实体、方块实体的画法一致。写进游戏区块编译用的
     * {@link SectionBufferBuilderPack}(每个区块层一块缓冲,用到哪层才开哪层),最后每层出成一份网格,半透明层按到原点的距离排好。
     * 只往内存里写,不碰 GL(原版自己也是在工作线程上这样出区块网格的)。
     */
    private static Meshed meshBlocks(Prepared prepared) {
        long start = System.nanoTime();
        Scene scene = prepared.scene();
        SceneLevel level = prepared.level();
        Vec3 camera = prepared.camera().position();
        SectionBufferBuilderPack pack = new SectionBufferBuilderPack();
        Map<ChunkSectionLayer, BufferBuilder> builders = new LinkedHashMap<>();
        Function<ChunkSectionLayer, BufferBuilder> layerOf = layer -> builders.computeIfAbsent(layer,
                key -> new BufferBuilder(pack.buffer(key), PrimitiveTopology.QUADS, key.vertexFormat()));
        BlockQuadOutput quadOutput = (x, y, z, quad, instance) ->
                layerOf.apply(quad.materialInfo().layer()).putBlockBakedQuad(x, y, z, quad, instance);
        BlockQuadOutput opaqueQuadOutput = (x, y, z, quad, instance) ->
                layerOf.apply(ChunkSectionLayer.SOLID).putBlockBakedQuad(x, y, z, quad, instance);
        Map<ChunkSectionLayer, MeshData> layers = new LinkedHashMap<>();
        Meshed meshed = null;
        try {
            Minecraft game = Minecraft.getInstance();
            FluidRenderer fluids = new FluidRenderer(game.getModelManager().getFluidStateModelSet());
            boolean cutoutLeaves = game.options.cutoutLeaves().get();
            BlockAndTintGetter blocks = level;
            BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
            for (int y = 0; y < scene.sizeY(); y++) {
                for (int z = 0; z < scene.sizeZ(); z++) {
                    for (int x = 0; x < scene.sizeX(); x++) {
                        at.set(scene.min().getX() + x, scene.min().getY() + y, scene.min().getZ() + z);
                        BlockState state = level.getBlockState(at);
                        if (state.isAir()) {
                            continue;
                        }
                        FluidState fluid = state.getFluidState();
                        if (!fluid.isEmpty()) {
                            // 流体渲染器写的是区段内的坐标:包一层平移到场景里的位置
                            float dx = (float) ((at.getX() & ~15) - camera.x);
                            float dy = (float) ((at.getY() & ~15) - camera.y);
                            float dz = (float) ((at.getZ() & ~15) - camera.z);
                            fluids.tesselate(level, at, layer -> new Shifted(layerOf.apply(layer), dx, dy, dz), state, fluid);
                        }
                        if (state.getRenderShape() == RenderShape.MODEL) {
                            prepared.mesher().mesh(state, at, (float) (at.getX() - camera.x), (float) (at.getY() - camera.y),
                                    (float) (at.getZ() - camera.z),
                                    ModelBlockRenderer.forceOpaque(cutoutLeaves, state) ? opaqueQuadOutput : quadOutput);
                        }
                    }
                }
            }
            for (Map.Entry<ChunkSectionLayer, BufferBuilder> one : builders.entrySet()) {
                MeshData mesh = one.getValue().build();
                if (mesh == null) {
                    continue;
                }
                layers.put(one.getKey(), mesh);
                if (one.getKey() == ChunkSectionLayer.TRANSLUCENT) {
                    // 网格已是相机相对坐标:按到原点的距离排,和画的时候设的排序一致
                    mesh.sortQuads(pack.buffer(ChunkSectionLayer.TRANSLUCENT), VertexSorting.DISTANCE_TO_ORIGIN);
                }
            }
            meshed = new Meshed(pack, layers, System.nanoTime() - start);
            return meshed;
        } finally {
            if (meshed == null) {
                layers.values().forEach(MeshData::close);
                pack.close();
            }
        }
    }

    /** 流体渲染器写的顶点是区段内的坐标;这里平移到场景里的位置。 */
    private record Shifted(VertexConsumer to, float dx, float dy, float dz) implements VertexConsumer {

        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            to.addVertex(x + dx, y + dy, z + dz);
            return this;
        }

        @Override
        public VertexConsumer setColor(int red, int green, int blue, int alpha) {
            to.setColor(red, green, blue, alpha);
            return this;
        }

        @Override
        public VertexConsumer setColor(int argb) {
            to.setColor(argb);
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            to.setUv(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            to.setUv1(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            to.setUv2(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv3(float u, float v) {
            to.setUv3(u, v);
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            to.setNormal(x, y, z);
            return this;
        }

        @Override
        public VertexConsumer setLineWidth(float width) {
            to.setLineWidth(width);
            return this;
        }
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
        // 网格的坐标已是相机相对的,全局设置里的相机位置就得是零,不能用主画面的
        GpuBuffer mainGlobals = RenderSystem.getGlobalSettingsUniform();
        GlobalSettingsUniform globals = new GlobalSettingsUniform();
        globals.update(view.width(), view.height(), game.options.glintStrength().get(), 0L, 0f, 0, Vec3.ZERO,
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
                             () -> "numen look features", target.getColorTextureView(), Optional.empty(),
                             target.getDepthTextureView(), OptionalDouble.empty())) {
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

    // ---- 第四段:工作线程。读回的像素编成 JPEG ----

    private static Shot encode(Prepared prepared, Drawn drawn) {
        long start = System.nanoTime();
        byte[] jpeg;
        try (NativeImage image = drawn.image()) {
            jpeg = jpeg(image);
        }
        Scene scene = prepared.scene();
        SceneCamera camera = prepared.camera();
        Constants.LOG.info("[numen-look] box {}x{}x{}, camera looking {}: scene {} ms, blocks {} ms, drawing {} ms, jpeg {} ms, {} bytes",
                scene.sizeX(), scene.sizeY(), scene.sizeZ(), camera.facing(), prepared.took() / 1_000_000,
                drawn.meshTook() / 1_000_000, drawn.took() / 1_000_000, (System.nanoTime() - start) / 1_000_000, jpeg.length);
        return new Shot(jpeg, camera.facing(), scene.sizeX(), scene.sizeY(), scene.sizeZ(),
                drawn.marks().labelled(), drawn.marks().unlabelled(), drawn.marks().hidden(), drawn.entitiesNotDrawn(), drawn.blockEntitiesNotDrawn(), scene.omitted(), scene.partlyUnloaded());
    }

    /** 读回的 ARGB 像素转成 RGB,用 LWJGL 自带的 STB 编成 JPEG。 */
    private static byte[] jpeg(NativeImage image) {
        int width = image.getWidth();
        int height = image.getHeight();
        ByteBuffer rgb = MemoryUtil.memAlloc(width * height * 3);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        STBIWriteCallback sink = STBIWriteCallback.create((context, data, size) -> {
            byte[] chunk = new byte[size];
            MemoryUtil.memByteBuffer(data, size).get(chunk);
            out.write(chunk, 0, size);
        });
        try {
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    int argb = image.getPixel(x, y);
                    rgb.put((byte) (argb >> 16)).put((byte) (argb >> 8)).put((byte) argb);
                }
            }
            rgb.flip();
            if (STBImageWrite.stbi_write_jpg_to_func(sink, 0L, width, height, 3, rgb, JPEG_QUALITY) == 0) {
                throw new IllegalStateException("the picture could not be encoded as JPEG");
            }
            return out.toByteArray();
        } finally {
            sink.free();
            MemoryUtil.memFree(rgb);
        }
    }
}
