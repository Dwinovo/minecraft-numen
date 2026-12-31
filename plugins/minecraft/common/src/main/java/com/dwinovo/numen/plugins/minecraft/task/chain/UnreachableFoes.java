package com.dwinovo.numen.plugins.minecraft.task.chain;

import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * 记住刚刚判过「走不到也射不到」的敌对生物,免得 {@link MobDefenseChain} 下一刻立刻重开反击、把寻路预算烧死在原地。
 *
 * <p>压制不是永久放弃:冷却到点、她或目标挪开了足够远(绕出墙、垫出两格坑、怪掉进坑里),或她从没有可用远程武器变成有了可用远程武器,
 * 都会立刻解除,下一刻照常还手。过期条目随每刻刷新清理,表只保留冷却窗口内的实体 id。
 */
final class UnreachableFoes {

    /** 判为不可达后压制多久(游戏刻):留出足够让模型收到挨打事件并接管脱困的窗口(10 秒)。 */
    static final long COOLDOWN_TICKS = 10L * 20L;

    /** 她水平挪开这么多格即解除压制:大于原版一次普通击退(至多约 2.5 格),避免在坑里挨箭被击退就立刻重搜。 */
    static final double SELF_MOVE_RESET = 3.0;

    /** 目标水平挪开这么多格即解除压制:容忍远程怪在坑沿小幅走位,真绕出来靠近时解除。 */
    static final double MOB_MOVE_RESET = 4.0;

    /** 任意一方竖直变化这么多格即解除压制:大于原版原地起跳高度(约 1.25 格),能立刻识别垫出两格坑或怪掉进坑里。 */
    static final double VERTICAL_RESET = 1.75;

    private record Entry(long until, Vec3 selfPos, Vec3 mobPos, boolean hadRanged) {}

    private final Map<Integer, Entry> entries = new HashMap<>();

    /** 记录一只刚被判为不可达的目标。 */
    void mark(int id, long now, Vec3 selfPos, Vec3 mobPos, boolean hadRanged) {
        entries.put(id, new Entry(now + COOLDOWN_TICKS, selfPos, mobPos, hadRanged));
    }

    /** 没有正在压制的目标。 */
    boolean isEmpty() {
        return entries.isEmpty();
    }

    /**
     * 按当前时刻、她的位置和远程装备刷新整张表:到点的、她挪开足够远的、或她新拿到可用远程武器的条目全部解除。
     */
    void refresh(long now, Vec3 selfPos, boolean hasRanged) {
        if (entries.isEmpty()) {
            return;
        }
        entries.values().removeIf(entry -> entry.until <= now
                || (!entry.hadRanged && hasRanged)
                || moved(entry.selfPos, selfPos, SELF_MOVE_RESET));
    }

    /**
     * 这一只此刻是否仍被压制。若目标自己挪开了足够远,当场解除压制并返回 {@code false}。
     * 调用前需已按本刻状态调用 {@link #refresh}。
     */
    boolean suppressed(int id, Vec3 mobPos) {
        Entry entry = entries.get(id);
        if (entry == null) {
            return false;
        }
        if (moved(entry.mobPos, mobPos, MOB_MOVE_RESET)) {
            entries.remove(id);
            return false;
        }
        return true;
    }

    /** 此刻仍被压制的所有实体 id 快照:用来预填进新开的反击账本,免得另一只可达怪触发还手时又先去碰墙后的旧目标。 */
    Set<Integer> activeIds() {
        return Set.copyOf(entries.keySet());
    }

    /** 身体死亡等终局时清空,不留旧世界的实体 id。 */
    void clear() {
        entries.clear();
    }

    private static boolean moved(Vec3 from, Vec3 to, double horizontalLimit) {
        if (Math.abs(to.y - from.y) >= VERTICAL_RESET) {
            return true;
        }
        double dx = to.x - from.x;
        double dz = to.z - from.z;
        return dx * dx + dz * dz >= horizontalLimit * horizontalLimit;
    }
}
