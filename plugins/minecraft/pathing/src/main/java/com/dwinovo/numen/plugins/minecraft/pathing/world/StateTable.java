package com.dwinovo.numen.plugins.minecraft.pathing.world;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.LongSupplier;

import net.minecraft.world.level.block.state.BlockState;

/**
 * 按方块状态查的表:一种状态算一次、之后只读。状态是驻留对象,表键就是状态本身,几个搜索线程同时查是安全的。
 *
 * <p>规划里每展开一个节点要查几百次(碰撞箱、语义种类),并发哈希表每次查都要算哈希、过一遍桶,前面再放一张直接映射的小表:
 * 状态按它自己的哈希落进一个槽,槽里放着"状态加结论",对上了就是结论,对不上才去并发哈希表里取、再顶掉槽里的。槽里的
 * 条目只有 final 字段,线程间不加锁地读写也是安全的(读到的要么是旧条目、要么是写完的新条目)。
 *
 * <p>结论依赖问来的答案的表(回答者会登记、撤回)挂一个版本来源:表里的内容是在某个版本下算出来的({@link Contents}),查的时候版本变了,
 * 整份内容换成一份空的、此后按需重算。换的是整份引用,不是就地清空:一个线程在换掉之前就开始算的结论只会写进它拿到的那份旧内容,
 * 不会混进新内容。作废的判断只在这里。
 */
final class StateTable<T> {

    private static final int SLOTS = 1 << 12;

    private record Entry<T>(BlockState state, T value) {}

    /** 一个版本下算出的全部结论:哈希表与它前面的直接映射小表一起换。 */
    private static final class Contents<T> {
        final long revision;
        final ConcurrentHashMap<BlockState, T> all = new ConcurrentHashMap<>();
        final Entry<?>[] slots = new Entry<?>[SLOTS];

        Contents(long revision) {
            this.revision = revision;
        }
    }

    private final Function<BlockState, T> compute;
    /** 结论依赖的版本;不依赖问来的答案的表为 null,内容永不作废。 */
    private final LongSupplier revision;
    private final AtomicReference<Contents<T>> contents;

    /** 结论只由状态本身决定的表。 */
    StateTable(Function<BlockState, T> compute) {
        this.compute = compute;
        this.revision = null;
        this.contents = new AtomicReference<>(new Contents<>(0));
    }

    /** 结论随 {@code revision} 变的表:版本一变,已算出的结论全部作废。 */
    StateTable(Function<BlockState, T> compute, LongSupplier revision) {
        this.compute = compute;
        this.revision = revision;
        // 第一次查时版本一定对不上,按当时的版本建第一份内容
        this.contents = new AtomicReference<>(new Contents<>(Long.MIN_VALUE));
    }

    @SuppressWarnings("unchecked")
    T of(BlockState state) {
        Contents<T> current = contents.get();
        if (revision != null) {
            // 先读版本再算:算的时候答案至少新到这个版本,算完版本又变了,下一次查就会发现、换掉
            long now = revision.getAsLong();
            if (current.revision != now) {
                current = renewed(current, now);
            }
        }
        int slot = System.identityHashCode(state) & (SLOTS - 1);
        Entry<?> entry = current.slots[slot];
        if (entry != null && entry.state == state) {
            return (T) entry.value;
        }
        T value = current.all.computeIfAbsent(state, compute);
        current.slots[slot] = new Entry<>(state, value);
        return value;
    }

    /** 换上 {@code now} 版本的空内容;别的线程抢先换了,用它换的那一份(版本不对的话下一次查再换)。 */
    private Contents<T> renewed(Contents<T> stale, long now) {
        Contents<T> fresh = new Contents<>(now);
        return contents.compareAndSet(stale, fresh) ? fresh : contents.get();
    }
}
