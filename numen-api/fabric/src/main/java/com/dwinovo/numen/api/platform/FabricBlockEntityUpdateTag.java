package com.dwinovo.numen.api.platform;

import com.dwinovo.numen.api.platform.services.IBlockEntityUpdateTag;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.storage.TagValueInput;

/** Fabric 的 {@link IBlockEntityUpdateTag}:原版客户端收到区块里的方块实体数据就是直接读。 */
public final class FabricBlockEntityUpdateTag implements IBlockEntityUpdateTag {

    @Override
    public void apply(BlockEntity blockEntity, CompoundTag updateTag, HolderLookup.Provider registries) {
        blockEntity.loadWithComponents(TagValueInput.create(ProblemReporter.DISCARDING, registries, updateTag));
    }
}
