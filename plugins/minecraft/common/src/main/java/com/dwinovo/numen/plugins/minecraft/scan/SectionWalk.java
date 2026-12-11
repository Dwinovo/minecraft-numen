package com.dwinovo.numen.plugins.minecraft.scan;

import com.dwinovo.numen.plugins.minecraft.Constants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;

/**
 * 一次球形范围的走法,全仓读"这一圈里有什么"的地方只走这一遍:从中心所在 chunk 起按 {@link RingSpiral} 逐环外扩走 chunk 列,
 * 每列内 section 的顺序问 {@link SearchGeometry#sectionOrder},整节在球外的不读,没加载的列跳过并计数(绝不去加载它),
 * 每刻推进多少归 {@link SearchBudget},一次最多看 {@link #MAX_SECTIONS} 节,停在哪一刻、下一刻从哪接着来都记在这里。
 * 走到的每一节读成什么,由插进来的 {@link Reader} 定:找目标方块({@link BlockSearch})经共享索引收命中,清点方块种类
 * ({@link BlockCensus})逐格计数——同一个走法、两种读法。
 *
 * <p>结论——读了哪些、覆盖到哪、有没有截断——只取决于问法和世界,与机器快慢、索引冷热无关;慢机器只是晚几刻给。
 * 服务端主线程,由 {@link BlockSearch#tick} 在每刻的预算切片里推进。
 */
final class SectionWalk {

    /**
     * 一次最多看这么多节,看满就收工。按工作量截断而不是按时间:截断在哪一节只看问法和世界,
     * 快慢机器、冷热索引给出同一个答案。
     *
     * <p>主世界一列 24 节,32768 节约是 1365 列,即边长 37 个 chunk 的方块——视距 18 在她周围加载的全部列;
     * 默认视距 10 加载的 441 列整个都在里面,32 chunk 半径的搜索在寻常服务器上看不满。
     * 全是冷节时按每刻的读节配额要读七百来刻。
     */
    static final int MAX_SECTIONS = 32_768;

    /** 走到一节时要不要花一次读节配额:读索引里热的条目不花,真读地形才花。 */
    interface Permit {
        /** 拿到配额为 true(并记一节"真读");本刻配额用完为 false。 */
        boolean take();
    }

    /** 一节读成什么。 */
    interface Reader {
        /**
         * 读这一节(球内、列已加载)。需要真读地形时先 {@link Permit#take};拿不到就什么也不做、返回 false,下一刻再来这一节。
         */
        boolean read(LevelChunkSection section, int chunkX, int sectionY, int chunkZ, Permit permit);

        /** 走完第 {@code ring} 环后,读到的东西已经不可能被更远的换掉了吗(精确判据,提前收工与走满一致)。 */
        default boolean provedNearest(int ring) {
            return false;
        }

        /** 收集上限到了:手上的就是离中心最近的一片,不必再走。 */
        default boolean full() {
            return false;
        }

        /** 走完了,出结果之前的最后一步(命中排好序)。 */
        void finish();

        /** 日志里这次读到了什么,一小段话。 */
        String outcome();

        /** 这次走法不再用它了(结果交出去了,或被放弃):放下它为读而持有的东西。 */
        default void close() {
        }
    }

    private final ResourceKey<Level> dimension;
    private final BlockPos center;
    private final int radius;
    private final double radiusSq;
    private final Reader reader;
    private final int centerChunkX, centerChunkZ, maxRing;
    /** Section Y values in visit order — nearest layer first ({@link SearchGeometry#sectionOrder}). */
    private final int[] sectionOrder;
    private final int columnsTotal;

    private int startTick = -1;
    private int ring, perimIdx;
    private int columnsScanned, columnsUnloaded, sectionsRead;
    /** 看过的节(球内、已加载列里的),{@link #MAX_SECTIONS} 数的就是它。 */
    private int sectionsVisited;
    private boolean stoppedEarly, sectionCapHit, done;
    private final Permit permit = () -> {
        if (!SearchBudget.trySectionRead()) {
            return false;
        }
        sectionsRead++;
        return true;
    };

    // Column in progress (budget ran dry mid-column); null = fetch next.
    private ChunkAccess currentChunk;
    private int currentChunkX, currentChunkZ, sectionCursor;

    SectionWalk(ServerLevel level, BlockPos center, int radius, Reader reader) {
        this.dimension = level.dimension();
        this.center = center;
        this.radius = radius;
        this.radiusSq = (double) radius * radius;
        this.reader = reader;
        this.centerChunkX = SectionPos.blockToSectionCoord(center.getX());
        this.centerChunkZ = SectionPos.blockToSectionCoord(center.getZ());
        this.maxRing = SearchGeometry.maxRing(center.getX(), center.getZ(), radius);
        this.sectionOrder = SearchGeometry.sectionOrder(
                SectionPos.blockToSectionCoord(Math.max(center.getY() - radius, level.getMinBuildHeight())),
                SectionPos.blockToSectionCoord(Math.min(center.getY() + radius, level.getMaxBuildHeight())),
                SectionPos.blockToSectionCoord(center.getY()));
        int side = 2 * maxRing + 1;
        this.columnsTotal = side * side;
    }

    /** 走完之后的覆盖账。 */
    Coverage coverage() {
        return new Coverage(columnsScanned, columnsUnloaded, columnsTotal, sectionCapHit, stoppedEarly, reader.full());
    }

    /** 一次走法一行日志,带齐排查要的:问了什么、得到什么、为什么停、花了多少。"她找不到 X"看停因加没加载的列数就答得出。 */
    void log(MinecraftServer server, String label, String outcome) {
        Constants.LOG.info("[numen-scan] {} r={} → {} | {} | {}/{} columns read,"
                        + " {} not loaded, {} section(s) visited, {} read | {} tick(s)",
                label, radius, outcome, stopReason(), columnsScanned, columnsTotal, columnsUnloaded, sectionsVisited,
                sectionsRead, startTick < 0 ? 0 : server.getTickCount() - startTick);
    }

    private String stopReason() {
        if (sectionCapHit) return "section cap";
        if (stoppedEarly) return "proved nearest at ring " + ring;
        if (reader.full()) return "collect cap";
        return "covered the whole radius";
    }

    /** @return true when the walk is over ({@link #coverage} is final). */
    boolean step(MinecraftServer server) {
        if (done) {
            return true;
        }
        ServerLevel level = server.getLevel(dimension);
        if (level == null) {
            return done = true;
        }
        if (startTick < 0) {
            startTick = server.getTickCount();
        }
        while (true) {
            if (currentChunk == null && !nextColumn(level)) {
                return done = true;   // spiral exhausted
            }
            // Read the in-progress column one section at a time, nearest layer first.
            while (sectionCursor < sectionOrder.length) {
                if (!SearchBudget.withinTime()) {
                    return false;
                }
                Read read = readSection(level, sectionOrder[sectionCursor]);
                if (read == Read.CAPPED) {
                    sectionCapHit = true;
                    return done = true;
                }
                if (read == Read.NO_PERMIT) {
                    return false;
                }
                sectionCursor++;
                if (reader.full()) {
                    // Ring order means what we have is the nearest area anyway.
                    return done = true;
                }
            }
            currentChunk = null;
            columnsScanned++;
        }
    }

    /** 读一节的结果。 */
    private enum Read {
        /** 读完了,或这一节不在要看的范围里。 */
        DONE,
        /** 要真读地形而本刻配额用完:什么也没做,下一刻从这一节接着来。 */
        NO_PERMIT,
        /** 这一节该看,但已经看满 {@link #MAX_SECTIONS} 节:走法到此为止。 */
        CAPPED
    }

    private Read readSection(ServerLevel level, int sectionY) {
        int index = level.getSectionIndexFromSectionY(sectionY);
        if (index < 0 || index >= currentChunk.getSectionsCount() || !touchesSphere(sectionY)) {
            return Read.DONE;
        }
        if (sectionsVisited >= MAX_SECTIONS) {
            return Read.CAPPED;
        }
        if (!reader.read(currentChunk.getSection(index), currentChunkX, sectionY, currentChunkZ, permit)) {
            return Read.NO_PERMIT;
        }
        sectionsVisited++;
        return Read.DONE;
    }

    /** 这一节的立方体离中心最近的那一点在球内吗——整节在球外的不读。 */
    private boolean touchesSphere(int sectionY) {
        double dx = axisGap(center.getX(), SectionPos.sectionToBlockCoord(currentChunkX));
        double dy = axisGap(center.getY(), SectionPos.sectionToBlockCoord(sectionY));
        double dz = axisGap(center.getZ(), SectionPos.sectionToBlockCoord(currentChunkZ));
        return dx * dx + dy * dy + dz * dz <= radiusSq;
    }

    /** 一个坐标到 [base, base+15] 的距离;在区间内为 0。 */
    private static double axisGap(int c, int base) {
        return c < base ? base - c : Math.max(0, c - (base + 15));
    }

    /**
     * Resolve the next spiral column into {@link #currentChunk}, tallying and
     * skipping columns whose chunk isn't loaded. Returns false only when the
     * spiral is exhausted — walking past unloaded terrain costs one cache lookup
     * per column, so it needs no permit and never defers to the next tick.
     */
    private boolean nextColumn(ServerLevel level) {
        while (ring <= maxRing) {
            if (perimIdx >= RingSpiral.perimeter(ring)) {
                if (reader.provedNearest(ring)) {
                    // The nearest `want` are already closer than anything the next ring could hold.
                    stoppedEarly = true;
                    return false;
                }
                ring++;
                perimIdx = 0;
                continue;
            }
            int[] d = RingSpiral.offset(ring, perimIdx++);
            int cx = centerChunkX + d[0];
            int cz = centerChunkZ + d[1];
            ChunkAccess chunk = BlockScanner.loadedChunk(level, cx, cz);
            if (chunk == null) {
                columnsUnloaded++;
                continue;
            }
            currentChunk = chunk;
            currentChunkX = cx;
            currentChunkZ = cz;
            sectionCursor = 0;
            return true;
        }
        return false;
    }
}
