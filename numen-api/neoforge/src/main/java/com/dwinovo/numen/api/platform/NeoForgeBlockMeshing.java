package com.dwinovo.numen.api.platform;

import com.dwinovo.numen.api.platform.services.IBlockMeshing;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.data.ModelData;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;

/**
 * NeoForge 的 {@link IBlockMeshing}:与它的 {@code SectionCompiler} 一致,模型数据取方块实体的快照再交模型补全,
 * 模型自己报要画在哪几层,每一层各画一遍。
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
        return (state, pos, pose, layers, random) -> mesh(dispatcher, level, snapshot, state, pos, pose, layers, random);
    }

    private static void mesh(BlockRenderDispatcher dispatcher, BlockAndTintGetter level, Map<BlockPos, ModelData> snapshot,
                             BlockState state, BlockPos pos, PoseStack pose, Function<RenderType, VertexConsumer> layers,
                             RandomSource random) {
        var model = dispatcher.getBlockModel(state);
        ModelData modelData = model.getModelData(level, pos, state, snapshot.getOrDefault(pos, ModelData.EMPTY));
        random.setSeed(state.getSeed(pos));
        for (RenderType layer : model.getRenderTypes(state, random, modelData)) {
            dispatcher.renderBatched(state, pos, level, pose, layers.apply(layer), true, random, modelData, layer);
        }
    }
}
