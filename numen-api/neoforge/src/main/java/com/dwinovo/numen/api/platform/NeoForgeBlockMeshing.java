package com.dwinovo.numen.api.platform;

import com.dwinovo.numen.api.platform.services.IBlockMeshing;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.BlockStateModelSet;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.CardinalLighting;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;
import net.neoforged.neoforge.model.data.ModelData;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

/**
 * NeoForge 的 {@link IBlockMeshing}:与它的 {@code SectionCompiler} 一致,模型数据取方块实体的快照、由模型据此收集部件,
 * 部件里每个四边形自己带着要画在哪一层。
 */
public final class NeoForgeBlockMeshing implements IBlockMeshing {

    @Override
    public Mesher prepare(ModelBlockRenderer renderer, BlockStateModelSet models, BlockAndTintGetter level,
                          Collection<BlockEntity> blockEntities) {
        Map<BlockPos, ModelData> snapshot = new HashMap<>();
        for (BlockEntity blockEntity : blockEntities) {
            ModelData data = blockEntity.getModelData();
            if (data != ModelData.EMPTY) {
                snapshot.put(blockEntity.getBlockPos(), data);
            }
        }
        BlockAndTintGetter snapshotted = new Snapshotted(level, snapshot);
        return (state, pos, x, y, z, output) -> renderer.tesselateBlock(output, x, y, z, snapshotted, pos, state,
                models.get(state), state.getSeed(pos));
    }

    /** 这一格方块实体的模型数据照快照给,其余原样交给场景;模型据此收集部件。 */
    private record Snapshotted(BlockAndTintGetter level, Map<BlockPos, ModelData> data) implements BlockAndTintGetter {

        @Override
        public ModelData getModelData(BlockPos pos) {
            return data.getOrDefault(pos, ModelData.EMPTY);
        }

        @Override
        public CardinalLighting cardinalLighting() {
            return level.cardinalLighting();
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
