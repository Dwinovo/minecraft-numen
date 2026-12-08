package com.dwinovo.numen.api.entity;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * 她的手挖出来了什么(同伴的是 {@link NumenPlayer#harvest})。她的手每挖碎一格——原版 {@code ServerPlayerGameMode.destroyBlock},
 * 秒破、累着进度挖碎、服务端延迟落地的都走这里——这一挖生成的掉落物(方块本身的、连带碎掉的火把、箱子里的东西)在这里记下。只记,
 * 不捡:掉落物照原版落在地上,带着原版的拾取冷却,她走近了由原版捡起来,和真玩家一样。经验球不在里面,照原版飞向她。
 *
 * <p>这是身体的事:谁驱动她的手都一样(挖掘的活、走路途中挖的、左键点一下)。
 *
 * <p>干活的人要在回执里说"这一趟挖出了什么"时开一本账({@link #open}):从开到收,她的手挖出来的每一件掉落物。没人开账时什么也不记。
 *
 * <p>只在服务端主线程上用。
 */
public final class Harvest {

    /**
     * 她的手挖出来的一件掉落物:生成那一刻是什么、几个,和这只实体本身。之后它被捡走、并进旁边的一堆、烧掉,这只实体就不在了
     * ({@code entity.isRemoved()}),{@code item}、{@code count} 仍是生成那一刻的。
     */
    public record Drop(ItemEntity entity, Item item, int count) {}

    /** 一本账:从开到 {@link #close},她的手挖出来的掉落物,按生成的先后。 */
    public final class Ledger {

        private final List<Drop> drops = new ArrayList<>();

        private Ledger() {}

        /** 记下的掉落物,按生成的先后。 */
        public List<Drop> drops() {
            return List.copyOf(drops);
        }

        /** 收账:之后挖出来的不再记。可以重复调。 */
        public void close() {
            ledgers.remove(this);
        }
    }

    private final List<Ledger> ledgers = new ArrayList<>();

    Harvest() {}

    /** 开一本账:从这一刻起她的手挖出来的掉落物记进来,直到 {@link Ledger#close}。 */
    public Ledger open() {
        Ledger ledger = new Ledger();
        ledgers.add(ledger);
        return ledger;
    }

    /** 这一挖生成的掉落物记进开着的每一本账。 */
    private void record(List<ItemEntity> spawned) {
        if (ledgers.isEmpty()) {
            return;
        }
        for (ItemEntity entity : spawned) {
            Drop drop = new Drop(entity, entity.getItem().getItem(), entity.getItem().getCount());
            for (Ledger ledger : ledgers) {
                ledger.drops.add(drop);
            }
        }
    }

    // ==================== 平台挂点(都在服务端主线程) ====================
    // 下面三个入口是平台挂点:平台把"谁的手正在挖碎一格、这一挖生成了哪些掉落物"告诉这里,common 不知道是谁在调。
    // breakStarts/breakEnds 成对嵌套(destroyBlock 里可再触发 destroyBlock),breakEnds 在 breakStarts 之后无论挖成没成都要调。

    /** 正在挖碎一格的那几层,按 destroyBlock 的嵌套;不是同伴的那一层不收掉落物({@code drops} 为 null)。 */
    private record Breaking(NumenPlayer her, List<ItemEntity> drops) {}

    private static final Deque<Breaking> BREAKING = new ArrayDeque<>();

    /**
     * {@code destroyBlock} 开始:{@code player} 的手正在挖碎一格。<b>平台挂点。</b>模组上由 {@code ServerPlayerGameModeHarvestMixin}
     * 包住 {@code ServerPlayerGameMode.destroyBlock} 调。调用方保证:在这一挖生成任何掉落物之前调,每次对应一次 {@link #breakEnds}。
     */
    public static void breakStarts(ServerPlayer player) {
        BREAKING.push(player instanceof NumenPlayer her ? new Breaking(her, new ArrayList<>()) : new Breaking(null, null));
    }

    /**
     * 这一挖生成了一只实体:是掉落物、挖的是同伴,就记下。<b>平台挂点。</b>模组上由 {@code ServerLevelHarvestMixin}
     * 在 {@code ServerLevel.addFreshEntity} 真把实体放进世界时调。
     * 调用方保证:在 {@link #breakStarts}/{@link #breakEnds} 之间才有意义,别的时候调什么也不做。
     */
    public static void added(Entity entity) {
        if (entity instanceof ItemEntity item && !BREAKING.isEmpty() && BREAKING.peek().drops() != null) {
            BREAKING.peek().drops().add(item);
        }
    }

    /**
     * {@code destroyBlock} 结束(成败都调):挖的是同伴,这一挖生成的掉落物记进她开着的账。<b>平台挂点</b>,与 {@link #breakStarts}
     * 同一处调。
     */
    public static void breakEnds() {
        Breaking done = BREAKING.pop();
        if (done.her() != null) {
            done.her().harvest().record(done.drops());
        }
    }
}
