package com.dwinovo.numen.api.platform;

import com.dwinovo.numen.api.platform.services.IBlockEntityUpdateTag;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.storage.TagValueInput;

/** NeoForge 的 {@link IBlockEntityUpdateTag}:客户端收到区块里的方块实体数据走 {@code handleUpdateTag},模组在那里读自己的更新数据。 */
public final class NeoForgeBlockEntityUpdateTag implements IBlockEntityUpdateTag {

    @Override
    public void apply(BlockEntity blockEntity, CompoundTag updateTag, HolderLookup.Provider registries) {
        blockEntity.handleUpdateTag(TagValueInput.create(ProblemReporter.DISCARDING, registries, updateTag));
    }
}
