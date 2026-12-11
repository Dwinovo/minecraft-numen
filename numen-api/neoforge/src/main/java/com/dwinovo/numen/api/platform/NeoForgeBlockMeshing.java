package com.dwinovo.numen.api.platform;

import com.dwinovo.numen.api.platform.services.IBlockMeshing;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.block.model.BlockModelPart;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;
import net.neoforged.neoforge.model.data.ModelData;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * NeoForge 的 {@link IBlockMeshing}:与它的 {@code SectionCompiler} 一致,模型数据取方块实体的快照、由模型据此收集部件,
 * 部件各自报要画在哪一层,按层交给方块渲染器。
 */
public final class NeoForgeBlockMeshing implements IBlockMeshing {

    @Override
    public Mesher prepare(BlockRenderDispatcher dispatcher, BlockAndTintGetter level, Collection<BlockEntity> blockEntities) {
        Map<BlockPos, ModelData> snapshot = new HashMap<>();
        for (BlockEntity blockEntity : blockEntities) {
            ModelData data = blockEntity.getModelData();
            if (data != ModelData.EMPTY) {
                snapshot.put(blockEntity.getBlockPos(), data);
            }
        }
        BlockAndTintGetter snapshotted = new Snapshotted(level, snapshot);
        List<BlockModelPart> parts = new ArrayList<>();
        return (state, pos, pose, layers, random) -> mesh(dispatcher, snapshotted, parts, state, pos, pose, layers, random);
    }

    private static void mesh(BlockRenderDispatcher dispatcher, BlockAndTintGetter level, List<BlockModelPart> parts,
                             BlockState state, BlockPos pos, PoseStack pose, Function<ChunkSectionLayer, VertexConsumer> layers,
                             RandomSource random) {
        random.setSeed(state.getSeed(pos));
        parts.clear();
        dispatcher.getBlockModel(state).collectParts(level, pos, state, random, parts);
        dispatcher.renderBatched(state, pos, level, pose, layers, true, parts);
    }

    /** 这一格方块实体的模型数据照快照给,其余原样交给场景;模型据此收集部件。 */
    private record Snapshotted(BlockAndTintGetter level, Map<BlockPos, ModelData> data) implements BlockAndTintGetter {

        @Override
        public ModelData getModelData(BlockPos pos) {
            return data.getOrDefault(pos, ModelData.EMPTY);
        }

        @Override
        public float getShade(Direction direction, boolean shade) {
            return level.getShade(direction, shade);
        }

        @Override
        public LevelLightEngine getLightEngine() {
            return level.getLightEngine();
        }

        @Override
        public int getBlockTint(BlockPos pos, ColorResolver resolver) {
            return level.getBlockTint(pos, resolver);
        }

        @Override
        public BlockEntity getBlockEntity(BlockPos pos) {
            return level.getBlockEntity(pos);
        }

        @Override
        public BlockState getBlockState(BlockPos pos) {
            return level.getBlockState(pos);
        }

        @Override
        public FluidState getFluidState(BlockPos pos) {
            return level.getFluidState(pos);
        }

        @Override
        public int getHeight() {
            return level.getHeight();
        }

        @Override
        public int getMinY() {
            return level.getMinY();
        }
    }
}
