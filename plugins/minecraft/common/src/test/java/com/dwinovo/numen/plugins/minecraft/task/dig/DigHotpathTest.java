package com.dwinovo.numen.plugins.minecraft.task.dig;

import com.dwinovo.numen.plugins.minecraft.NumenApiFixture;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

@Tag("mc")
class DigHotpathTest {

    @BeforeAll
    static void boot() {
        NumenApiFixture.install();
    }

    @Test
    void chunkCacheReusesLookupAndDistinguishesUnloadedFromAir() {
        Map<ChunkPos, Map<BlockPos, BlockState>> loaded = new HashMap<>();
        BlockPos stonePos = new BlockPos(5, 64, 5);
        BlockPos airPos = new BlockPos(6, 64, 6);
        BlockPos negPos = new BlockPos(-1, 64, -1);
        loaded.put(new ChunkPos(0, 0), Map.of(stonePos, Blocks.STONE.defaultBlockState()));
        loaded.put(new ChunkPos(-1, -1), Map.of(negPos, Blocks.IRON_ORE.defaultBlockState()));

        AtomicInteger lookups = new AtomicInteger();
        DigCompanionTask.ChunkCache<Map<BlockPos, BlockState>> cache = new DigCompanionTask.ChunkCache<>(
                (cx, cz) -> {
                    lookups.incrementAndGet();
                    return loaded.get(new ChunkPos(cx, cz));
                },
                (chunk, pos) -> chunk.getOrDefault(pos.immutable(), Blocks.AIR.defaultBlockState()));

        assertEquals(Blocks.STONE.defaultBlockState(), cache.stateIfLoaded(stonePos.getX(), stonePos.getY(), stonePos.getZ()));
        assertEquals(Blocks.AIR.defaultBlockState(), cache.stateIfLoaded(airPos.getX(), airPos.getY(), airPos.getZ()));
        assertEquals(1, lookups.get());

        assertEquals(Blocks.IRON_ORE.defaultBlockState(), cache.stateIfLoaded(negPos.getX(), negPos.getY(), negPos.getZ()));
        assertEquals(Blocks.AIR.defaultBlockState(), cache.stateIfLoaded(-16, 64, -16));
        assertEquals(2, lookups.get());

        assertEquals(Blocks.STONE.defaultBlockState(), cache.stateIfLoaded(stonePos.getX(), stonePos.getY(), stonePos.getZ()));
        assertEquals(2, lookups.get());

        assertNull(cache.stateIfLoaded(32, 64, 0));
        assertNull(cache.stateIfLoaded(47, 70, 15));
        assertEquals(3, lookups.get());
    }
}
