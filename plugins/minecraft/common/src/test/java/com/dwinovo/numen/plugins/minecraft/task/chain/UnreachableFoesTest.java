package com.dwinovo.numen.plugins.minecraft.task.chain;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 不可达敌对生物的压制与解除判据:冷却窗口、位移(含坑内击退与坑沿走位容忍、出坑/坠坑的竖直变化)与新拿到可用远程武器。
 */
class UnreachableFoesTest {

    private static final Vec3 SELF = new Vec3(0.5, 64.0, 0.5);
    private static final Vec3 MOB = new Vec3(3.5, 64.0, 0.5);

    @Test
    void staysSuppressedUntilCooldownExpires() {
        UnreachableFoes foes = new UnreachableFoes();
        foes.mark(10, 100, SELF, MOB, false);

        foes.refresh(100 + UnreachableFoes.COOLDOWN_TICKS - 1, SELF, false);
        assertTrue(foes.suppressed(10, MOB));

        foes.refresh(100 + UnreachableFoes.COOLDOWN_TICKS, SELF, false);
        assertFalse(foes.suppressed(10, MOB));
        assertTrue(foes.isEmpty());
    }

    /** 坑里挨箭被击退(< 3 格)或原地起跳(< 1.75 格)不解除压制;真走开或垫脚爬出两格坑立刻解除。 */
    @Test
    void selfMovementIgnoresKnockbackAndJumpButResetsOnEscape() {
        UnreachableFoes foes = new UnreachableFoes();
        foes.mark(10, 0, SELF, MOB, false);

        // 坑内挨箭击退(水平 2.4 格,起跳 0.9 格)
        foes.refresh(10, SELF.add(2.4, 0.9, 0.0), false);
        assertTrue(foes.suppressed(10, MOB));

        // 原地起跳最高点(约 1.25 格)
        foes.refresh(15, SELF.add(0.0, 1.25, 0.0), false);
        assertTrue(foes.suppressed(10, MOB));

        // 垫脚爬出两格坑(竖直 +2.0 格)
        foes.refresh(20, SELF.add(0.0, 2.0, 0.0), false);
        assertFalse(foes.suppressed(10, MOB));

        // 重新标记后水平走出 3 格(绕出墙/走离原地)同样立刻解除
        foes.mark(10, 20, SELF, MOB, false);
        foes.refresh(30, SELF.add(UnreachableFoes.SELF_MOVE_RESET, 0.0, 0.0), false);
        assertFalse(foes.suppressed(10, MOB));
    }

    /** 骷髅在坑沿小幅左右走位(< 4 格)不解除压制;怪掉进两格坑或绕出墙移动足够远时立刻解除。 */
    @Test
    void mobMovementIgnoresRimStrafingButResetsOnDropOrDetour() {
        UnreachableFoes foes = new UnreachableFoes();
        Vec3 rimSkeleton = new Vec3(4.5, 66.0, 0.5);
        foes.mark(20, 0, SELF, rimSkeleton, false);

        foes.refresh(10, SELF, false);
        assertTrue(foes.suppressed(20, rimSkeleton.add(2.5, 0.0, 1.5)), "坑沿走位约 2.9 格仍应压制");

        // 骷髅掉进两格坑(竖直 -2 格)
        assertFalse(foes.suppressed(20, rimSkeleton.add(0.0, -2.0, 0.0)));
        assertTrue(foes.isEmpty());

        // 墙后僵尸绕路移动 >= 4 格
        foes.mark(21, 10, SELF, MOB, false);
        foes.refresh(20, SELF, false);
        assertFalse(foes.suppressed(21, MOB.add(0.0, 0.0, UnreachableFoes.MOB_MOVE_RESET)));
    }

    /** 从无远程武器变成有可用远程武器立即解除;判不可达时本来就有弓(无弹道)的不会反复解除。 */
    @Test
    void gainingRangedWeaponResetsOnlyWhenPreviouslyWithoutOne() {
        UnreachableFoes foes = new UnreachableFoes();
        foes.mark(1, 0, SELF, MOB, false);
        foes.mark(2, 0, SELF, MOB.add(1.0, 0.0, 0.0), true);

        foes.refresh(5, SELF, true);
        assertFalse(foes.suppressed(1, MOB), "之前没弓现在有了,应立刻重试远程");
        assertTrue(foes.suppressed(2, MOB.add(1.0, 0.0, 0.0)), "之前就有弓只是没弹道,不该立刻重搜");
        assertEquals(Set.of(2), foes.activeIds());

        // 失去弓不会让不可达目标变得可达
        foes.refresh(10, SELF, false);
        assertTrue(foes.suppressed(2, MOB.add(1.0, 0.0, 0.0)));
    }

    @Test
    void clearDropsAllSuppressedIds() {
        UnreachableFoes foes = new UnreachableFoes();
        foes.mark(1, 0, SELF, MOB, false);
        foes.mark(2, 0, SELF, MOB, false);
        assertEquals(Set.of(1, 2), foes.activeIds());

        foes.clear();
        assertTrue(foes.isEmpty());
        assertFalse(foes.suppressed(1, MOB));
    }
}
