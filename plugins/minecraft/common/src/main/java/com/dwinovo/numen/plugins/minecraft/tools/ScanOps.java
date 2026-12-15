package com.dwinovo.numen.plugins.minecraft.tools;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.sdk.BlockAt;
import com.dwinovo.numen.api.sdk.Doc;
import com.dwinovo.numen.api.sdk.Pending;
import com.dwinovo.numen.plugins.minecraft.scan.BlockCensus;
import com.dwinovo.numen.plugins.minecraft.scan.BlockScanner;
import com.dwinovo.numen.plugins.minecraft.scan.BlockSearch;
import com.dwinovo.numen.plugins.minecraft.scan.Coverage;
import com.dwinovo.numen.plugins.minecraft.scan.VeinFlood;
import net.minecraft.util.Mth;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * {@code minecraft.find_blocks} 一类看方块的几个函数的实现(登记在 {@link com.dwinovo.numen.plugins.minecraft.tools.perception.ScanApi}):
 * 找几种方块在哪({@link #blocks})、最近的一个({@link #nearest})、一圈里有哪些种类({@link #types})、一条矿脉({@link #vein})。
 * 找与清点是按刻分片的({@link BlockSearch}),看完的那一刻才有值;脉是在已加载的区块里当场读的。只是看,什么也不存、不问权限:
 * 要再用,程序就拿着这份结果,或再看一次;挖不挖得成由挖的那一下过权限层。
 */
public final class ScanOps {

    /** 看多远的上限(格)。 */
    public static final int MAX_RADIUS = 192;
    private static final int MIN_RADIUS = 1;

    private ScanOps() {}

    /** 一种方块在清点里的一行。 */
    @Doc("One kind of block around you.")
    public record BlockType(@Doc("Its id, minecraft:stone.") String name,
                            @Doc("How many of it are within the radius.") int count,
                            @Doc("The one nearest to where you stand.") BlockAt nearest) {}

    /**
     * 半径内这几种方块,近的在前,看完那一刻有值。{@code count} 不写是半径内全部(受收集上限与它的那句话约束),写了是最近的
     * 那几个。没看全时(没加载的区块、搜到上限)那句话随值交回,写进程序的回执:只交一串方块,分不清"半径里没有铁"和"半径里大半没看",
     * 她每次都会读成前一种。
     */
    public static Pending<List<BlockAt>> blocks(NumenPlayer self, int radius, Set<Block> targets, Integer count) {
        Pending<List<BlockAt>> out = Pending.create();
        ServerLevel level = self.serverLevel();
        int want = count == null ? BlockSearch.MAX_COLLECT : Mth.clamp(count, 1, BlockSearch.MAX_COLLECT);
        BlockSearch.start(self.getUUID(), level, self.blockPosition(), clamp(radius), want, targets, result -> {
            report(out, result.coverage());
            out.complete(live(level, targets, result.matches(), want));
        });
        return out;
    }

    /** 半径内离她最近的那一个,没有是空;{@link #blocks} 问一个。 */
    public static Pending<java.util.Optional<BlockAt>> nearest(NumenPlayer self, int radius, Set<Block> targets) {
        return blocks(self, radius, targets, 1).then(found -> found.stream().findFirst());
    }

    /**
     * 半径内每一种非空气的方块各有几格、最近的是哪一格,按各自最近的那一格由近及远。走法与 {@link #blocks} 是同一个。
     */
    public static Pending<List<BlockType>> types(NumenPlayer self, int radius) {
        Pending<List<BlockType>> out = Pending.create();
        BlockSearch.census(self.getUUID(), self.serverLevel(), self.blockPosition(), clamp(radius), result -> {
            report(out, result.coverage());
            out.complete(result.kinds().stream().map(ScanOps::type).toList());
        });
        return out;
    }

    private static BlockType type(BlockCensus.Kind kind) {
        BlockAt nearest = BlockAt.of(kind.nearest(), kind.state());
        return new BlockType(nearest.name(), kind.count(), nearest);
    }

    /**
     * 一条脉:从 {@code start} 那一格起,同一种方块、彼此相邻(26 个邻格,对角也算)连成的那些格,离起点不超过 {@code radius} 格,
     * 至多 {@code count} 格,近她的在前。只读已加载的区块,从不加载。起点那里已经不是这种方块(换了、成了空气)是空。
     * 在 {@code count} 或半径处停下、那边还有时,那句话随值交回。
     *
     * @param kind 起点应有的方块;只给了位置是 null,里面是什么就是什么
     */
    public static Pending<List<BlockAt>> vein(NumenPlayer self, BlockPos start, Block kind, int radius, int wanted) {
        ServerLevel level = self.serverLevel();
        int count = Mth.clamp(wanted, 1, BlockSearch.MAX_COLLECT);
        Pending<List<BlockAt>> out = Pending.create();
        BlockState first = state(level, start);
        if (first == null || first.isAir() || kind != null && first.getBlock() != kind) {
            out.complete(List.of());
            return out;
        }
        Block block = first.getBlock();
        int limit = clamp(radius);
        VeinFlood.Flood flood = VeinFlood.run(start, limit, count, pos -> {
            BlockState there = state(level, pos);
            return there == null ? VeinFlood.Cell.UNLOADED
                    : there.getBlock() == block ? VeinFlood.Cell.SAME : VeinFlood.Cell.OTHER;
        });
        // report 一次只留最后一句:几件事并成一句说
        List<String> notes = new ArrayList<>(2);
        if (flood.moreByCount() || flood.moreByRadius()) {
            notes.add("The vein goes on past where it was read: it stopped at "
                    + (flood.moreByCount() ? count + " blocks" : limit + " blocks from the start")
                    + "; read it again from another of its blocks, or with a larger count or radius, to see the rest.");
        }
        if (flood.moreUnloaded()) {
            notes.add("The vein runs into chunks that are not loaded, so what is there is UNKNOWN, not absent; walk "
                    + "that way and read it again.");
        }
        if (!notes.isEmpty()) {
            out.report(String.join(" ", notes));
        }
        Vec3 her = self.position();
        out.complete(flood.cells().stream()
                .sorted(Comparator.comparingDouble(p -> Vec3.atCenterOf(p).distanceToSqr(her)))
                .map(p -> BlockAt.of(p, first)).toList());
        return out;
    }

    /** 这一格此刻的状态;区块没加载是 null(不去加载)。 */
    private static BlockState state(ServerLevel level, BlockPos pos) {
        ChunkAccess chunk = BlockScanner.loadedChunk(level, pos.getX() >> 4, pos.getZ() >> 4);
        return chunk == null ? null : chunk.getBlockState(pos);
    }

    /** 搜索收的命中按此刻的世界再核一遍(走完到回话之间可能变了),不再是目标的不算,至多 {@code want} 个。 */
    private static List<BlockAt> live(ServerLevel level, Set<Block> targets, List<BlockScanner.Hit> hits, int want) {
        List<BlockAt> out = new ArrayList<>();
        for (BlockScanner.Hit hit : hits) {
            BlockState now = level.getBlockState(hit.pos());
            if (targets.contains(now.getBlock())) {
                out.add(BlockAt.of(hit.pos(), now));
                if (out.size() >= want) {
                    break;
                }
            }
        }
        return out;
    }

    private static int clamp(int radius) {
        return Mth.clamp(radius, MIN_RADIUS, MAX_RADIUS);
    }

    private static void report(Pending<?> out, Coverage coverage) {
        String note = coverageNote(coverage);
        if (note != null) {
            out.report("Only part of the radius was read: " + note + ".");
        }
    }

    /**
     * 这次看实际看到了哪些,说给她的话——看全了是 null。
     */
    static String coverageNote(Coverage res) {
        List<String> notes = new ArrayList<>(3);
        String capped = res.sectionCapNote();
        if (capped != null) {
            notes.add(capped);
        }
        if (res.collectCapHit()) {
            notes.add("stopped at " + BlockSearch.MAX_COLLECT + " matching blocks — only the part nearest you "
                    + "was read; search a smaller radius");
        }
        if (res.columnsUnloaded() > 0) {
            notes.add(res.columnsUnloaded() + " of " + res.columnsTotal() + " chunk columns in this "
                    + "radius are not loaded, so they were not searched — blocks out there are "
                    + "UNKNOWN, not absent; walk that way and scan again to find out");
        }
        return notes.isEmpty() ? null : String.join("; ", notes);
    }
}
