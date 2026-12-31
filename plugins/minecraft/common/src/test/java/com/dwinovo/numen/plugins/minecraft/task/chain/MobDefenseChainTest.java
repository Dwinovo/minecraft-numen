package com.dwinovo.numen.plugins.minecraft.task.chain;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.BodyHold;
import com.dwinovo.numen.api.task.Task;
import com.dwinovo.numen.api.task.TaskState;
import com.dwinovo.numen.plugins.minecraft.task.chain.MobDefenseChain.Mode;
import com.dwinovo.numen.plugins.minecraft.task.chain.MobDefenseChain.Port;
import com.dwinovo.numen.plugins.minecraft.task.chain.MobDefenseChain.Scan;
import com.dwinovo.numen.plugins.minecraft.task.chain.MobDefenseChain.SeenMob;
import com.dwinovo.numen.plugins.minecraft.task.combat.AttackTaskRecord;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link MobDefenseChain} 面对不可达威胁时的状态机回归测试(Issue #275):
 * 隔墙仇恨与落入两格坑被骷髅射击时,反击任务判 NO_PATH 收场后不再下一刻无限重开,
 * 立刻收场归还身体控制权,同时对新出现的可达怪、位移、冷却到期与拿到远程武器照常响应。
 */
class MobDefenseChainTest {

    /** 假世界与假应对任务:直接驱动真实的 {@link MobDefenseChain} 状态机,不依赖服务端。 */
    private static final class FakePort implements Port {
        long now;
        HostileResponse setting = HostileResponse.FIGHT;
        Vec3 selfPos = new Vec3(0.5, 64.0, 0.5);
        boolean hasRanged;
        List<SeenMob> after = List.of();
        List<SeenMob> dangers = List.of();
        final Deque<Function<AttackTaskRecord, Task>> fights = new ArrayDeque<>();
        final Deque<Task> flees = new ArrayDeque<>();
        final List<AttackTaskRecord> startedFights = new ArrayList<>();
        final List<Mode> accounts = new ArrayList<>();
        int fleesStarted;

        void setThreats(SeenMob... mobs) {
            List<SeenMob> list = List.of(mobs);
            this.after = list;
            this.dangers = list;
        }

        void queueFight(Function<AttackTaskRecord, Task> factory) {
            fights.addLast(factory);
        }

        void queueFlee(Task task) {
            flees.addLast(task);
        }

        @Override public long gameTime(NumenPlayer companion) { return now; }
        @Override public HostileResponse setting(NumenPlayer companion) { return setting; }
        @Override public Vec3 selfPos(NumenPlayer companion) { return selfPos; }
        @Override public boolean hasRanged(NumenPlayer companion) { return hasRanged; }
        @Override public Scan scan(NumenPlayer companion) { return new Scan(after, dangers); }

        @Override
        public Task startFlee(NumenPlayer companion) {
            fleesStarted++;
            return flees.isEmpty() ? scripted(TaskState.RUNNING) : flees.removeFirst();
        }

        @Override
        public Task startFight(NumenPlayer companion, AttackTaskRecord record) {
            startedFights.add(record);
            return fights.isEmpty() ? scripted(TaskState.RUNNING) : fights.removeFirst().apply(record);
        }

        @Override
        public Vec3 livePos(NumenPlayer companion, int id) {
            for (SeenMob mob : after) {
                if (mob.id() == id) {
                    return mob.pos();
                }
            }
            return null;
        }

        @Override public void releaseControls(NumenPlayer companion) {}

        @Override
        public void account(NumenPlayer companion, Mode mode, long began, Collection<Mob> seen, BodyHold held) {
            accounts.add(mode);
        }
    }

    /** 模拟真实 {@link com.dwinovo.numen.plugins.minecraft.task.combat.AttackCompanionTask} 的两刻收场:第一刻判 NO_PATH 标不可达,第二刻返 SUCCESS。 */
    private static Function<AttackTaskRecord, Task> noPathOn(int... unreachableIds) {
        return record -> new Task() {
            private int ticks;

            @Override
            public TaskState tick(NumenPlayer companion) {
                if (ticks++ == 0) {
                    for (int id : unreachableIds) {
                        record.unreachable(id);
                    }
                    return TaskState.RUNNING;
                }
                return TaskState.SUCCESS;
            }

            @Override
            public boolean dealingWith(NumenPlayer companion, Entity attacker) {
                return ticks <= 1;
            }

            @Override public void stop(NumenPlayer companion, StopReason why) {}
            @Override public String name() { return "attack_no_path"; }
        };
    }

    private static Task scripted(TaskState... states) {
        return new Task() {
            private int index;

            @Override
            public TaskState tick(NumenPlayer companion) {
                return states[Math.min(index++, states.length - 1)];
            }

            @Override public void stop(NumenPlayer companion, StopReason why) {}
            @Override public String name() { return "scripted"; }
        };
    }

    private static boolean step(MobDefenseChain chain, FakePort port) {
        if (chain.canRun(null)) {
            chain.tick(null);
            return true;
        }
        return false;
    }

    /**
     * 场景 1(隔墙僵尸):僵尸隔着一格墙仍在危险半径内,反击任务判 NO_PATH 收场后,本能立刻放手不再重开,把控制权交还给模型。
     */
    @Test
    void walledZombieDoesNotTriggerInfiniteRestartLoop() {
        FakePort port = new FakePort();
        MobDefenseChain chain = new MobDefenseChain(port);
        SeenMob zombie = new SeenMob(101, new Vec3(2.5, 64.0, 0.5), null);
        port.setThreats(zombie);
        port.queueFight(noPathOn(101));

        // 第 0 刻:触发并开场,第一刻判 NO_PATH 记入 unreachable
        port.now = 0;
        assertTrue(step(chain, port));
        assertEquals(1, port.startedFights.size());
        assertNotNull(chain.hold(null));

        // 第 1 刻:AttackCompanionTask 返回 SUCCESS,本能记下 101 不可达并立刻收场放手
        port.now = 1;
        assertTrue(step(chain, port));
        assertNull(chain.hold(null), "剩下的威胁都不可达,应立刻松开身体占用");
        assertEquals(List.of(Mode.FIGHT), port.accounts);

        // 第 2..20 刻:僵尸仍在墙后处于危险半径内,本能持续让位且不再创建新的反击任务
        for (int t = 2; t <= 20; t++) {
            port.now = t;
            assertFalse(step(chain, port), "tick " + t + " 不应重新接管身体");
        }
        assertEquals(1, port.startedFights.size(), "不得反复创建 AttackCompanionTask");
        assertEquals(1, port.accounts.size(), "不得重复结算本能账单");
    }

    /**
     * 场景 2(落入两格坑被骷髅射击):每箭都刷新 lastHurtByMob 使骷髅持续在 dangers 里;
     * 判不可达后本能放手(不再拦截 companion_hurt),坑内击退与骷髅坑沿走位都不重开;她垫脚爬出两格坑后立刻恢复反击。
     */
    @Test
    void skeletonAboveTwoBlockPitYieldsUntilCompanionClimbsOut() {
        FakePort port = new FakePort();
        MobDefenseChain chain = new MobDefenseChain(port);
        port.selfPos = new Vec3(0.5, 62.0, 0.5);
        SeenMob skeleton = new SeenMob(202, new Vec3(4.5, 64.0, 0.5), null);
        port.setThreats(skeleton);
        port.queueFight(noPathOn(202));

        port.now = 0;
        assertTrue(step(chain, port));
        port.now = 1;
        assertTrue(step(chain, port));
        assertNull(chain.hold(null));
        assertFalse(chain.dealingWith(null, null), "放手后不再声称正在应付,确保后续挨箭能叫醒模型");

        // 坑内挨箭击退 1.8 格、骷髅在坑沿小幅走位 2.5 格:都不应抢回控制权
        port.now = 10;
        port.selfPos = new Vec3(2.3, 62.0, 0.5);
        port.setThreats(new SeenMob(202, new Vec3(4.5, 64.0, 3.0), null));
        assertFalse(step(chain, port));
        assertEquals(1, port.startedFights.size());

        // 模型接管并垫脚爬出两格坑(y: 62 -> 64):立刻解除压制并重新开打
        port.now = 40;
        port.selfPos = new Vec3(1.5, 64.0, 0.5);
        port.queueFight(r -> scripted(TaskState.RUNNING));
        assertTrue(step(chain, port));
        assertEquals(2, port.startedFights.size());
    }

    /**
     * 第一只隔墙压制期间,第二只可达怪走进来:立刻反击第二只,并且把第一只预填进新账本的 unreachable,免得又先去寻路第一只;
     * 第二只打完后第一只的冷却不被重置,也不再为第一只重开反击。
     */
    @Test
    void respondsImmediatelyToSecondReachableMobWhilePreSeedingSuppressedOne() {
        FakePort port = new FakePort();
        MobDefenseChain chain = new MobDefenseChain(port);
        SeenMob walled = new SeenMob(101, new Vec3(2.5, 64.0, 0.5), null);
        SeenMob reachable = new SeenMob(102, new Vec3(0.5, 64.0, 2.5), null);
        port.setThreats(walled);
        port.queueFight(noPathOn(101));

        // 101 判不可达并收场
        port.now = 0;
        assertTrue(step(chain, port));
        port.now = 1;
        assertTrue(step(chain, port));
        assertNull(chain.hold(null));

        // 第 50 刻:102 走进来,立刻开第二场反击
        port.now = 50;
        port.setThreats(walled, reachable);
        port.queueFight(r -> scripted(TaskState.SUCCESS));
        assertTrue(step(chain, port));
        assertEquals(2, port.startedFights.size());
        assertEquals(Set.of(101), port.startedFights.get(1).unreachable(),
                "新开的反击账本应已预填被压制的 101,直奔 102");

        // 第 51 刻起:102 已打倒,只剩 101 在墙后;正常走完 CALM_GRACE_TICKS 收场,且期间不会为 101 重开反击
        port.setThreats(walled);
        for (int t = 51; t < 50 + MobDefenseChain.CALM_GRACE_TICKS; t++) {
            port.now = t;
            assertTrue(step(chain, port));
        }
        assertEquals(2, port.startedFights.size());

        port.now = 50 + MobDefenseChain.CALM_GRACE_TICKS;
        assertFalse(step(chain, port), "宽限期到后应正常收场");
        assertEquals(2, port.accounts.size());

        // 101 的原始冷却起点仍是第 1 刻(未因第 50 刻的第二场被刷新):第 1 + COOLDOWN_TICKS 刻准时重试
        port.now = 1 + UnreachableFoes.COOLDOWN_TICKS - 1;
        assertFalse(step(chain, port));
        port.now = 1 + UnreachableFoes.COOLDOWN_TICKS;
        port.queueFight(r -> scripted(TaskState.RUNNING));
        assertTrue(step(chain, port));
        assertEquals(3, port.startedFights.size());
    }

    /** 冷却到期后重新尝试。 */
    @Test
    void retriesAfterCooldownExpires() {
        FakePort port = new FakePort();
        MobDefenseChain chain = new MobDefenseChain(port);
        SeenMob zombie = new SeenMob(101, new Vec3(2.5, 64.0, 0.5), null);
        port.setThreats(zombie);
        port.queueFight(noPathOn(101));

        port.now = 10;
        assertTrue(step(chain, port));
        port.now = 11;
        assertTrue(step(chain, port));
        assertNull(chain.hold(null));

        port.now = 11 + UnreachableFoes.COOLDOWN_TICKS - 1;
        assertFalse(step(chain, port));

        port.now = 11 + UnreachableFoes.COOLDOWN_TICKS;
        port.queueFight(r -> scripted(TaskState.RUNNING));
        assertTrue(step(chain, port));
        assertEquals(2, port.startedFights.size());
    }

    /** 目标自己掉进坑里或绕出来挪开足够远,立刻解除压制并反击。 */
    @Test
    void retriesImmediatelyWhenUnreachableMobDropsOrMovesSignificantly() {
        FakePort port = new FakePort();
        MobDefenseChain chain = new MobDefenseChain(port);
        port.selfPos = new Vec3(0.5, 62.0, 0.5);
        port.setThreats(new SeenMob(202, new Vec3(4.5, 64.0, 0.5), null));
        port.queueFight(noPathOn(202));

        port.now = 0;
        assertTrue(step(chain, port));
        port.now = 1;
        assertTrue(step(chain, port));
        assertNull(chain.hold(null));

        // 骷髅掉进坑里(y: 64 -> 62)
        port.now = 5;
        port.setThreats(new SeenMob(202, new Vec3(1.5, 62.0, 0.5), null));
        port.queueFight(r -> scripted(TaskState.RUNNING));
        assertTrue(step(chain, port));
        assertEquals(2, port.startedFights.size());
    }

    /** 原本没远程武器后来拿到弓和箭立刻重试;原本就有弓只是没弹道则不会死循环。 */
    @Test
    void retriesWhenRangedWeaponAcquiredButDoesNotLoopWhenAlreadyArmedWithoutLos() {
        FakePort port = new FakePort();
        MobDefenseChain chain = new MobDefenseChain(port);
        SeenMob skeleton = new SeenMob(301, new Vec3(5.5, 66.0, 0.5), null);
        port.setThreats(skeleton);
        port.hasRanged = false;
        port.queueFight(noPathOn(301));

        port.now = 0;
        assertTrue(step(chain, port));
        port.now = 1;
        assertTrue(step(chain, port));
        assertNull(chain.hold(null));

        // 拿到弓箭 -> 立刻重试
        port.now = 10;
        port.hasRanged = true;
        port.queueFight(noPathOn(301));
        assertTrue(step(chain, port));
        port.now = 11;
        assertTrue(step(chain, port));
        assertNull(chain.hold(null));
        assertEquals(2, port.startedFights.size());

        // 此时已有弓但仍无弹道 -> 不再重开死循环
        port.now = 12;
        assertFalse(step(chain, port));
        port.now = 20;
        assertFalse(step(chain, port));
        assertEquals(2, port.startedFights.size());
    }

    /** 躲避模式在坑里退不掉转入背水一战,目标仍不可达时同样收场放手,整场只收一份账。 */
    @Test
    void fleeCorneredFallbackToUnreachableFightYieldsWithSingleAccount() {
        FakePort port = new FakePort();
        MobDefenseChain chain = new MobDefenseChain(port);
        port.setting = HostileResponse.FLEE;
        port.selfPos = new Vec3(0.5, 62.0, 0.5);
        port.setThreats(new SeenMob(401, new Vec3(4.5, 64.0, 0.5), null));
        port.queueFlee(scripted(TaskState.FAILED));
        port.queueFight(noPathOn(401));

        // 第 0 刻:躲避失败,切到 FIGHT
        port.now = 0;
        assertTrue(step(chain, port));
        assertEquals(1, port.fleesStarted);
        assertEquals(0, port.startedFights.size());

        // 第 1..2 刻:背水一战判 401 不可达并收场
        port.now = 1;
        assertTrue(step(chain, port));
        port.now = 2;
        assertTrue(step(chain, port));
        assertNull(chain.hold(null));
        assertEquals(List.of(Mode.FIGHT), port.accounts);

        // 第 3 刻:不再重启躲避或反击
        port.now = 3;
        assertFalse(step(chain, port));
        assertEquals(1, port.fleesStarted);
        assertEquals(1, port.startedFights.size());
    }

    /** 死亡清空不可达记录;被更高优先本能抢占则保留。 */
    @Test
    void deathClearsSuppressionWhilePreemptionPreservesIt() {
        FakePort port = new FakePort();
        MobDefenseChain chain = new MobDefenseChain(port);
        SeenMob zombie = new SeenMob(501, new Vec3(2.5, 64.0, 0.5), null);
        port.setThreats(zombie);
        port.queueFight(noPathOn(501));

        port.now = 0;
        assertTrue(step(chain, port));
        port.now = 1;
        assertTrue(step(chain, port));

        // 被摔落/换气抢占后仍压制
        chain.stop(null, Task.StopReason.PREEMPTED);
        port.now = 2;
        assertFalse(step(chain, port));

        // 死亡后清空,下次遇到立刻响应
        chain.stop(null, Task.StopReason.BODY_GONE);
        port.now = 3;
        port.queueFight(r -> scripted(TaskState.RUNNING));
        assertTrue(step(chain, port));
        assertEquals(2, port.startedFights.size());
    }

    /** 普通可达战斗收场后依然走满 CALM_GRACE_TICKS,确保先后走上来的多波怪算作同一场应对。 */
    @Test
    void normalReachableFightStillHonorsCalmGraceWindow() {
        FakePort port = new FakePort();
        MobDefenseChain chain = new MobDefenseChain(port);
        SeenMob wave1 = new SeenMob(601, new Vec3(2.5, 64.0, 0.5), null);
        SeenMob wave2 = new SeenMob(602, new Vec3(2.5, 64.0, 0.5), null);
        port.setThreats(wave1);
        port.queueFight(r -> scripted(TaskState.SUCCESS));

        port.now = 0;
        assertTrue(step(chain, port));
        assertNotNull(chain.hold(null), "普通打赢后应进入宽限期,不立刻收场");

        // 中间 20 刻没有怪,仍在同一场里
        port.setThreats();
        port.now = 20;
        assertTrue(step(chain, port));
        assertTrue(port.accounts.isEmpty());

        // 第 25 刻第二波走进来,接着在同一场里打完
        port.now = 25;
        port.setThreats(wave2);
        port.queueFight(r -> scripted(TaskState.SUCCESS));
        assertTrue(step(chain, port));

        port.setThreats();
        port.now = 25 + MobDefenseChain.CALM_GRACE_TICKS - 1;
        assertTrue(step(chain, port));
        assertTrue(port.accounts.isEmpty());

        port.now = 25 + MobDefenseChain.CALM_GRACE_TICKS;
        assertFalse(step(chain, port));
        assertEquals(List.of(Mode.FIGHT), port.accounts, "两波怪合计只收一份账");
    }

    /** 放弃第一只不可达目标的同一刻场上已有另一只可达危险:本能不提前收场,下一刻在同一场里直接转打第二只。 */
    @Test
    void doesNotEndEpisodeWhenAnotherReachableDangerIsAlreadyPresent() {
        FakePort port = new FakePort();
        MobDefenseChain chain = new MobDefenseChain(port);
        SeenMob walled = new SeenMob(701, new Vec3(2.5, 64.0, 0.5), null);
        SeenMob reachable = new SeenMob(702, new Vec3(0.5, 64.0, 2.5), null);
        port.setThreats(walled);
        port.queueFight(noPathOn(701));

        port.now = 0;
        assertTrue(step(chain, port));

        // 第 1 刻:702 已在危险列表里,同时第一场反击放弃 701 收场
        port.now = 1;
        port.setThreats(walled, reachable);
        assertTrue(step(chain, port));
        assertNotNull(chain.hold(null), "场上还有可达的 702,不应提前收场");
        assertTrue(port.accounts.isEmpty());

        // 第 2 刻:在同一场里立刻对 702 开打,且 701 已预填为不可达
        port.now = 2;
        port.queueFight(r -> scripted(TaskState.RUNNING));
        assertTrue(step(chain, port));
        assertEquals(2, port.startedFights.size());
        assertEquals(Set.of(701), port.startedFights.get(1).unreachable());
        assertTrue(port.accounts.isEmpty());
    }

    /** 判不可达那一只若在收场前已经不在世界里,不写入压制表。 */
    @Test
    void vanishedUnreachableTargetIsNotRecordedInSuppressionTable() {
        FakePort port = new FakePort();
        MobDefenseChain chain = new MobDefenseChain(port);
        SeenMob zombie = new SeenMob(801, new Vec3(2.5, 64.0, 0.5), null);
        port.setThreats(zombie);
        port.queueFight(noPathOn(801));

        port.now = 0;
        assertTrue(step(chain, port));

        // 第 1 刻收场前僵尸已消失(after 为空、livePos 返回 null)
        port.now = 1;
        port.setThreats();
        assertTrue(step(chain, port));
        // 没压制任何活目标:走正常宽限期而非立刻收场
        assertNotNull(chain.hold(null));

        port.now = 1 + MobDefenseChain.CALM_GRACE_TICKS;
        assertFalse(step(chain, port));
        assertEquals(1, port.accounts.size());

        // 若同 id 再次出现(未写入压制表),应立即触发
        port.now = 1 + MobDefenseChain.CALM_GRACE_TICKS + 1;
        port.setThreats(zombie);
        port.queueFight(r -> scripted(TaskState.RUNNING));
        assertTrue(step(chain, port));
        assertEquals(2, port.startedFights.size());
    }
}
