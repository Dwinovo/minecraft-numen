package com.dwinovo.numen.plugins.minecraft.combat;

import com.dwinovo.numen.plugins.minecraft.combat.Battlefield.Foe;

import org.junit.jupiter.api.Test;

import java.util.List;

import static com.dwinovo.numen.plugins.minecraft.combat.AttackPlan.Action;
import static com.dwinovo.numen.plugins.minecraft.combat.AttackPlan.Move;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 这一刻该做什么、对谁做。
 *
 * <p>判据吃的是<b>整个局面</b>而不是一个目标——那正是"她一边打史莱姆一边被苦力怕炸死"的
 * 病根:全局的危险在单目标的描述里无处安放。
 */
class AttackPlanTest {

    private static final double REACH = 4.0;

    private static Foe mob(int id, double distance) {
        return new Foe(id, distance, false, false, true, true, true);
    }

    /** 引信在走的爬行者。 */
    private static Foe creeper(int id, double distance) {
        return new Foe(id, distance, true, true, true, true, true);
    }

    /** 引信还没点着的爬行者 —— 判据眼里就是一只普通怪。 */
    private static Foe idleCreeper(int id, double distance) {
        return new Foe(id, distance, true, false, true, true, true);
    }

    private static Battlefield field(boolean melee, boolean ranged, Foe... foes) {
        return new Battlefield(REACH, melee, ranged, List.of(foes));
    }

    // ==================== 够不够得着 ====================

    @Test
    void withinReachSheSwings() {
        Move m = AttackPlan.decide(field(true, true, mob(1, 3.0)), null);
        assertEquals(Action.SKIRMISH, m.action());
        assertEquals(1, m.foeId());
    }

    /** 有弓也照样走过去砍:走得到就不该花箭。 */
    @Test
    void reachableButFarSheWalksThereRatherThanSpendArrows() {
        assertEquals(Action.SKIRMISH,
                AttackPlan.decide(field(true, true, mob(1, 20.0)), null).action());
    }

    /** 走不到才动用远程——恶魂、悬崖对面、柱子上的东西都归这一支。 */
    @Test
    void unreachableIsWhatBowsAreFor() {
        Foe far = new Foe(1, 20.0, false, false, true, false, true);
        assertEquals(Action.RANGED, AttackPlan.decide(field(true, true, far), null).action());
    }

    @Test
    void unreachableWithNoBowIsGivenUp() {
        Foe far = new Foe(1, 20.0, false, false, true, false, true);
        assertEquals(Action.SKIRMISH, AttackPlan.decide(field(true, false, far), null).action());
    }

    // ==================== 全局的危险 ====================

    /** 它退到安全线外了,就该回去接着打原来那只。 */
    @Test
    void onceTheBlastIsClearSheGoesBackToFighting() {
        Battlefield b = field(true, true, mob(1, 3.0), creeper(2, 9.0));
        assertEquals(Action.SKIRMISH, AttackPlan.decide(b, new Move(Action.SKIRMISH, 1)).action());
    }

    // ==================== 会炸的东西 ====================

    /**
     * 点着的爬行者<b>不再是一个独立动作</b>。它的危险半径就是爆炸波及范围(6.71 格),
     * 走位环的内沿自然把她顶到那之外 —— 曾经"躲爆炸"和"走位"是互斥的两个状态,
     * 躲的那一支还不还手。
     */
    @Test
    void aLitCreeperIsHandledByTheRingNotByAnAction() {
        Move m = AttackPlan.decide(field(true, true, creeper(1, 3.0)), null);
        assertEquals(Action.RANGED, m.action(), "有弓就远远射它");
    }

    /** 有弓:退到安全线外射它。 */
    @Test
    void withABowAnExplosiveTargetIsShotFromOutside() {
        Move m = AttackPlan.decide(field(true, true, creeper(1, 9.0)), null);
        assertEquals(Action.RANGED, m.action());
        assertEquals(1, m.foeId());
    }

    /**
     * 挑不出目标但还有东西在追她 —— <b>照样走位,不是逃跑</b>。
     *
     * <p>场上只剩一只点着的爬行者(她没弓打不了)时,拿着下界合金剑的满血玩家退七格引信就倒退了,用不着跑三十二格。
     * 要不要跑不归判据。
     */
    @Test
    void nothingWorthHittingIsStillNotAReasonToRun() {
        Move m = AttackPlan.decide(field(true, false, creeper(1, 3.0)), null);
        assertEquals(Action.SKIRMISH, m.action());
        assertEquals(AttackPlan.NO_FOE, m.foeId(), "全场的动作,不指向某一只");
    }

    /** 没弓时它不该抢走本来能打的那只。 */
    @Test
    void anUnfightableExplosiveDoesNotStealTheTurnFromAFightableMob() {
        Battlefield b = field(true, false, creeper(1, 8.0), mob(2, 9.0));
        Move m = AttackPlan.decide(b, null);
        assertEquals(Action.SKIRMISH, m.action());
        assertEquals(2, m.foeId(), "该去打那只僵尸,不是围着苦力怕打转");
    }

    /**
     * <b>引信没点着的爬行者就是一只普通怪。</b>她够得着 4 格、它 3 格才点火,中间那条一格宽
     * 的带能打到它而不触发。曾经"会炸的一律不当目标",于是她只会绕着走、永远解决不掉。
     */
    @Test
    void aCreeperThatHasNotLitYetIsJustAMob() {
        Move m = AttackPlan.decide(field(true, false, idleCreeper(1, 3.5)), null);
        assertEquals(Action.SKIRMISH, m.action());
        assertEquals(1, m.foeId());
    }

    /** 远一点就走过去 —— 和别的怪没有区别。 */
    @Test
    void anUnlitCreeperIsWalkedUpToLikeAnythingElse() {
        assertEquals(Action.SKIRMISH,
                AttackPlan.decide(field(true, false, idleCreeper(1, 9.0)), null).action());
    }

    // ==================== 打谁:先近的,但要有承诺 ====================

    @Test
    void theNearestOneGoesFirst() {
        Battlefield b = field(true, true, mob(1, 9.0), mob(2, 4.5));
        assertEquals(2, AttackPlan.decide(b, null).foeId());
    }

    /**
     * 选定之后打完再换。一群会分裂的史莱姆里"最近那只"每刻都在变,每次转向都会拆掉刚算好的
     * 路径——实测目标 id 在九只之间来回跳,同时刷了七十多次"新路径立刻判定到达"。
     */
    @Test
    void sheStaysOnTheOneSheChose() {
        Battlefield b = field(true, true, mob(1, 9.0), mob(2, 4.5));
        assertEquals(1, AttackPlan.decide(b, new Move(Action.SKIRMISH, 1)).foeId(),
                "上一刻在打 1,就算 2 更近也别转向");
    }

    /** 但它死了/不见了就该换人。 */
    @Test
    void whenTheChosenOneIsGoneShePicksAgain() {
        Battlefield b = field(true, true, mob(2, 4.5));
        assertEquals(2, AttackPlan.decide(b, new Move(Action.SKIRMISH, 1)).foeId());
    }

    // ==================== 近战迟滞 ====================

    /** 已经在挥击时,目标退开一点点不该让她立刻重新起步寻路。 */
    @Test
    void onceSwingingSheKeepsSwingingThroughSmallDrift() {
        Battlefield b = field(true, false, mob(1, 4.6));
        assertEquals(Action.SKIRMISH, AttackPlan.decide(b, new Move(Action.SKIRMISH, 1)).action());
    }

    /** 还没开打时不吃迟滞:同样 4.6 格,该走过去。 */
    @Test
    void beforeTheFirstSwingTheBandIsTheReachItself() {
        Battlefield b = field(true, false, mob(1, 4.6));
        assertEquals(Action.SKIRMISH, AttackPlan.decide(b, null).action());
    }

    /** 退得够远还是要追——迟滞是一条带,不是无限期豁免。 */
    @Test
    void driftingWellOutOfBandStillMeansWalking() {
        Battlefield b = field(true, false, mob(1, 7.0));
        assertEquals(Action.SKIRMISH, AttackPlan.decide(b, new Move(Action.SKIRMISH, 1)).action());
    }

    // ==================== 手上有什么 ====================

    /**
     * 只有弓的时候<b>远近都是弓战斗</b>,不再按距离在两个动作之间切。
     *
     * <p>切换那一版的病:近了给 SKIRMISH,而剑的环把她往 3.3 格拉 —— 比弓要的五格还近,
     * 于是她永远到不了射击距离,只会跟着怪一点点蹭。弓有自己的环,拉开这件事归它。
     */
    @Test
    void withOnlyABowItIsAlwaysABowFight() {
        assertEquals(Action.RANGED,
                AttackPlan.decide(field(false, true, mob(1, 3.0)), null).action());
        assertEquals(Action.RANGED,
                AttackPlan.decide(field(false, true, mob(1, 12.0)), null).action());
    }

    /** 但赤手打一只不还手的东西是正当的(模型点名让她去打一只鸡)。 */
    @Test
    void barehandedAgainstSomethingHarmlessIsFine() {
        Foe chicken = new Foe(1, 3.0, false, false, false, true, true);
        assertEquals(Action.SKIRMISH,
                AttackPlan.decide(field(false, false, chicken), null).action());
    }

    /**
     * <b>退不掉就打。</b>站着挨打是确定的死,背水一战至少有机会。判据自己从不跑:跑是躲避那一场应对的事,跑不掉它改成就地还手,
     * 这里交出来的就是怎么打。
     */
    @Test
    void corneredMeansFightingInsteadOfStandingStill() {
        Battlefield trapped = new Battlefield(REACH, true, true, List.of(mob(1, 3.0)));
        assertEquals(Action.SKIRMISH, AttackPlan.decide(trapped, null).action());
    }

    // ==================== 收场 ====================

    @Test
    void anEmptyFieldIsDone() {
        assertEquals(Action.DONE, AttackPlan.decide(field(true, true), null).action());
    }

    /** 没被授权的不算数——场上还有怪,但都不归这一场仗管。 */
    @Test
    void unauthorizedFoesDoNotKeepTheFightAlive() {
        Foe stranger = new Foe(1, 3.0, false, false, false, true, false);
        assertEquals(Action.DONE, AttackPlan.decide(field(true, true, stranger), null).action());
    }

    // ==================== 有人贴到危险半径里了 ====================

    /**
     * 有人进了它的危险半径就该挪窝,<b>不管她在打谁</b>。
     *
     * <p>判据曾经只看血量和爆炸:寻路已经在按危险半径挑落脚点了,判据照样说"过去打",
     * 吸引项一路把她往人堆里拉。而寻路的目标是<b>开路那一刻的快照</b>,别的怪走近了它不会
     * 自己失效——每刻用实时距离重问一遍的,只有这里。
     */
    @Test
    void someoneInsideHisRadiusMeansMovingFirst() {
        Battlefield b = field(true, true, mob(1, 5.0), mob(2, 2.0));
        assertEquals(Action.SKIRMISH, AttackPlan.decide(b, null).action());
    }

    /**
     * 出了半径就接着打,<b>不需要迟滞</b>——她的够到距离比对方的危险半径大出半格到一格
     * (僵尸 3.30 对 2.73),退到边缘就够。那条缝是原版碰撞箱给的,不是调出来的。
     */
    @Test
    void justOutsideTheRadiusSheFightsAgain() {
        Battlefield b = field(true, true, mob(1, 3.0));
        assertEquals(Action.SKIRMISH, AttackPlan.decide(b, null).action());
        assertEquals(Action.SKIRMISH,
                AttackPlan.decide(b, new Move(Action.SKIRMISH, AttackPlan.NO_FOE)).action());
    }

    /** 退无可退时不许再退 —— 站着挨打是确定的死,打至少有机会。 */
    @Test
    void corneredSheFightsAnyway() {
        var boxedIn = new Battlefield(REACH, true, true,
                List.of(mob(1, 2.0), mob(2, 2.0)));
        assertEquals(Action.SKIRMISH, AttackPlan.decide(boxedIn, null).action());
    }

    /** 远处那些不该让她掉头就走 —— 只有进了半径的才算。 */
    @Test
    void distantMobsDoNotScareHer() {
        Battlefield b = field(true, true, mob(1, 3.0), mob(2, 8.0), mob(3, 11.0));
        assertEquals(Action.SKIRMISH, AttackPlan.decide(b, null).action());
    }

    // ==================== 空手 ====================

    /** 有武器才谈得上"换个地方打"。 */
    @Test
    void armedInsideTheRadiusIsAReposition() {
        assertEquals(Action.SKIRMISH,
                AttackPlan.decide(field(true, false, mob(1, 2.0)), null).action());
    }
}
