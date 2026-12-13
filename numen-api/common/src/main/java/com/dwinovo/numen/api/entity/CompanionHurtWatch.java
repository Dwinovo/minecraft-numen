package com.dwinovo.numen.api.entity;

/**
 * 她自己挨打的看护逻辑——纯 JVM,照 {@link OwnerHurtWatch} 的路子无头单测,
 * MC 侧的读取(伤害源/伤害量/血量/时刻)由 {@code NumenPlayer} 喂进来。
 *
 * <h2>和主人那份的差别</h2>
 * 主人挨打是<b>要不要去救</b>的问题,可以按血线分档慢慢来;她自己挨打是<b>要不要立刻应对</b>的问题
 * ——远处的弓箭手她看不见,不叫醒她就一直挨着。所以这里不按血线分档:实体伤害一律报急件,
 * 只用一个冷却窗口压住连击的刷屏。环境伤(摔落、岩浆)不报;拿着身体的那件事正在应付的攻击者打来的也不报
 * ({@code Task#dealingWith}):已经有人管了,叫醒模型只会切断她手上在跑的程序。
 */
public final class CompanionHurtWatch {

    /** 冷却窗口(游戏刻):一场连击每 5 秒至多叫醒一次。 */
    public static final long QUIET_TICKS = 100;

    /** 一次"她挨打":攻击者标签、结算前的伤害量、她的血量。 */
    public record Report(String attacker, float amount, float hp, float maxHp) {}

    /** 整场连击算一个对象:不管谁打的,窗口只有一个。 */
    private final QuietWindows<Boolean> quiet = new QuietWindows<>(QUIET_TICKS);

    /**
     * 每服务端 tick 喂一次。
     *
     * @param attacker 最近一次伤害的实体攻击者标签;null = 环境伤或没有新的伤害
     * @param amount   结算前的伤害量
     * @param hp       她当前血量
     * @param maxHp    她的最大血量
     * @param dealtWith 拿着身体的那件事正在应付这个攻击者;这一下不报,也不占冷却窗口
     * @param now      当前游戏刻
     */
    public Report poll(String attacker, float amount, float hp, float maxHp, boolean dealtWith, long now) {
        if (attacker == null || dealtWith || !quiet.admit(true, now)) {
            return null;
        }
        return new Report(attacker, amount, hp, maxHp);
    }
}
