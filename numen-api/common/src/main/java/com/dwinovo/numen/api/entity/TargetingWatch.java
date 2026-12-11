package com.dwinovo.numen.api.entity;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 谁盯上了她的看护——纯 JVM,照 {@link CompanionHurtWatch} 的路子无头单测,MC 侧的读取(半径内谁的攻击目标是她)由 {@link Vigil} 喂进来。
 *
 * <p>一只怪的攻击目标变成她,发一次;它一直盯着就不再发。放弃又盯上的抖动,和她挨打共用一把窗口({@link CompanionHurtWatch#QUIET_TICKS}):
 * 窗口里再盯上的不发,窗口过后它若还盯着,也不补发——那次盯上已经发过了。
 *
 * <p>急不急另算:按单只怪去抖拦不住一群怪——每只新盯上的各发一条急件,她的程序每来一只就被打断一次。所以急件用一把<b>全局</b>窗口,
 * 一个窗口里只有第一条是急件;她正在交手时都不急,新盯上的只送达。
 */
final class TargetingWatch<K> {

    private final QuietWindows<K> quiet = new QuietWindows<>(CompanionHurtWatch.QUIET_TICKS);
    private final QuietWindows<Boolean> urgent = new QuietWindows<>(CompanionHurtWatch.QUIET_TICKS);
    private Set<K> targeting = Set.of();

    /** 一条该报的:哪只,急不急。 */
    record Report<K>(K target, boolean urgent) {}

    /**
     * 每服务端 tick 喂一次。
     *
     * @param targetingNow 这一刻盯着她的(半径内)
     * @param now          当前游戏刻
     * @param fighting     她此刻正在和敌对生物交手:新盯上的都不急,也不占用急件窗口
     * @return 这一刻新盯上、该报的,按给的顺序
     */
    List<Report<K>> poll(Collection<K> targetingNow, long now, boolean fighting) {
        List<Report<K>> fresh = new ArrayList<>();
        for (K key : targetingNow) {
            if (!targeting.contains(key) && quiet.admit(key, now)) {
                fresh.add(new Report<>(key, !fighting && urgent.admit(true, now)));
            }
        }
        targeting = new HashSet<>(targetingNow);
        return fresh;
    }
}
