package com.dwinovo.numen.api.entity;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/** {@link Physics#clampVelocity} 的边界验证:正常速度原样返回,极端与非有限分量被钳制/归零。 */
class PhysicsTest {

    @Test
    void leavesInRangeVelocityUntouched() {
        Vec3 normal = new Vec3(0.25, -0.08, -3.9);
        assertSame(normal, Physics.clampVelocity(normal));
    }

    @Test
    void clampsExtremePositiveAndNegativeVelocity() {
        Vec3 extreme = new Vec3(973.46, 2716.05, -1069.77);
        Vec3 clamped = Physics.clampVelocity(extreme);
        assertEquals(Physics.MAX_AXIS_SPEED, clamped.x);
        assertEquals(Physics.MAX_AXIS_SPEED, clamped.y);
        assertEquals(-Physics.MAX_AXIS_SPEED, clamped.z);
    }

    @Test
    void zeroesNonFiniteVelocityComponents() {
        Vec3 nonFinite = new Vec3(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY);
        Vec3 clamped = Physics.clampVelocity(nonFinite);
        assertEquals(0.0, clamped.x);
        assertEquals(0.0, clamped.y);
        assertEquals(0.0, clamped.z);
    }
}
