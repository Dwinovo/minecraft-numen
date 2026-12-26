package com.dwinovo.numen.plugins.minecraft.task.chain;


import com.dwinovo.numen.plugins.minecraft.nav.Trip;
import com.dwinovo.numen.plugins.minecraft.nav.Terrain;
import com.dwinovo.numen.plugins.minecraft.pathing.spec.RouteSpec;
import com.dwinovo.numen.plugins.minecraft.pathing.world.Semantics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import java.util.function.Predicate;
import com.dwinovo.numen.api.entity.Controls;
import com.dwinovo.numen.api.task.Activity;
import com.dwinovo.numen.api.task.BodyHold;
import com.dwinovo.numen.api.task.ReflexAccount;
import com.dwinovo.numen.api.task.Task;
import com.dwinovo.numen.api.task.TaskState;
import com.dwinovo.numen.api.entity.NumenPlayer;

/**
 * Autonomous positional-recovery survival chain. It wakes when the walk she is on says it is not
 * progressing ({@link Trip#progressing}: for a second the body neither moved nor got any work done, nor was it
 * waiting for a route) — the signature of a body wedged against geometry while the route keeps pushing — spikes
 * above the LLM task and drives a short break-out burst (turn to a new heading, walk forward, hop), then drops
 * back. An idle body is never on a walk, so it will not wake during legitimate idle; whether she is stuck is judged
 * in the pathing module alone, this chain only reacts.
 *
 * <p>On the ground, aim for one loaded, standable neighbour and recheck it during the attempt.
 * In flight, vary the heading without jumping. Both attempts are bounded by {@link #WANDER_TICKS}.
 * Let the navigator drive again for {@link #REARM_TICKS} before another attempt.
 */
public final class UnstuckChain implements Task, com.dwinovo.numen.api.task.reflex.Reflex {

    /** Length of one break-out burst. */
    private static final int WANDER_TICKS = 30;
    /** 一阵挣脱之后,这么多刻不再醒:让路线从她挣到的地方接着走,走不动了它会再说。 */
    private static final int REARM_TICKS = 40;

    /** 这一阵挣脱开始的游戏刻;{@code wanderTicksLeft > 0} 时有意义。 */
    private long heldSince;
    private int wanderTicksLeft;
    private float wanderYaw;
    private int rearm;
    private static final RouteSpec GROUND = RouteSpec.defaults();
    private BlockPos exit;

    // Ground recovery takes one checked, level step. Leave climbs and drops to the navigator.
    static BlockPos exit(BlockPos here, Direction forward, Predicate<BlockPos> safe) {
        for (Direction direction : new Direction[]{forward.getOpposite(), forward.getClockWise(),
                forward.getCounterClockWise(), forward}) {
            BlockPos candidate = here.relative(direction);
            if (safe.test(candidate)) return candidate;
        }
        return null;
    }

    private static boolean safe(Terrain terrain, BlockPos cell) {
        return terrain.loaded(cell.getX(), cell.getZ()) && terrain.standingSpot(cell, GROUND)
                && openExit(cell, p -> terrain.loaded(p.getX(), p.getZ())
                    && !terrain.is(p, Semantics.Kind.LAVA)
                    && !terrain.is(p, Semantics.Kind.HAZARD),
                    p -> terrain.standingSpot(p, GROUND) || terrain.state(p).isSolid());
    }

    /** 脱困有惯性，拒绝紧贴熔岩、火焰或深坑的落点。看不清的边界不试。 */
    static boolean openExit(BlockPos landing, Predicate<BlockPos> clear, Predicate<BlockPos> grounded) {
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos side = landing.relative(d);
            if (!clear.test(side) || !clear.test(side.above()) || !clear.test(side.below())) return false;
            if (!grounded.test(side) && !grounded.test(side.below()) && !grounded.test(side.above())) {
                return false;
            }
        }
        return true;
    }

    @Override
    public boolean canRun(NumenPlayer companion) {
        if (wanderTicksLeft > 0) return true;   // finish the burst
        if (rearm > 0) {
            rearm--;
            return false;
        }
        Trip trip = Trip.current(companion);
        if (trip == null || trip.progressing()) return false;
        exit = null;
        if (companion.getAbilities().flying) return true;
        if (!companion.onGround()) return false;
        Terrain terrain = Terrain.of(companion);
        exit = exit(companion.blockPosition(), Direction.fromYRot(companion.getYRot()), p -> safe(terrain, p));
        if (exit == null) rearm = REARM_TICKS;
        return exit != null;
    }

    @Override
    public TaskState tick(NumenPlayer companion) {
        if (wanderTicksLeft <= 0) {
            // Flying has no supporting surface to select. Vary its heading between attempts.
            wanderTicksLeft = WANDER_TICKS;
            heldSince = companion.level().getGameTime();
            wanderYaw = companion.getYRot() + 137.0f;
        }
        boolean reached = exit != null && exit.equals(companion.blockPosition());
        boolean blocked = exit == null ? !companion.getAbilities().flying
                : !safe(Terrain.of(companion), exit) || !companion.onGround();
        BodyHold held = hold(companion);
        if (reached || blocked || wanderTicksLeft <= 1) {
            companion.controls().stop();
            rearm = REARM_TICKS;
            wanderTicksLeft = 0;
            ReflexAccount.finished(companion, held, "brk", Activity.of(reached
                            ? "numen_minecraft.reflex.freed" : "numen_minecraft.activity.unsticking"),
                    reached ? "Your body stepped onto adjacent ground to get unstuck."
                            : "Your body stopped its escape attempt. Check the path before proceeding.");
        } else {
            driveWander(companion);
            wanderTicksLeft--;
        }
        return TaskState.RUNNING;
    }

    @Override
    public BodyHold hold(NumenPlayer companion) {
        return wanderTicksLeft > 0 ? new BodyHold(id(), "Your body is working itself free of the terrain on its own.",
                Activity.of("numen_minecraft.activity.unsticking"), heldSince) : null;
    }

    @Override
    public void stop(NumenPlayer companion, StopReason why) {
        if (wanderTicksLeft > 0) companion.controls().stop();
        wanderTicksLeft = 0;
        exit = null;
    }

    @Override
    public String name() {
        return "unstuck";
    }

    // ---- Reflex roster paperwork (constitution §6) ----

    @Override
    public String id() {
        return name();
    }

    @Override
    public String describe() {
        return "when terrain traps you, you work yourself free";
    }

    /**
     * Face the chosen heading, hold forward, and hop every fifth tick to clear a lip/step. A flying body does not hop:
     * in creative flight jump is "up", and two presses within seven ticks are the double tap that switches flight off.
     */
    private void driveWander(NumenPlayer companion) {
        if (exit == null) {
            companion.setYRot(wanderYaw);
            companion.setYHeadRot(wanderYaw);
        } else {
            companion.look().faceToward(exit.getX() + 0.5, exit.getZ() + 0.5);
        }
        Controls keys = companion.controls();
        keys.stop();
        keys.press(Controls.Key.FORWARD);
        keys.release(Controls.Key.SPRINT);
        keys.set(Controls.Key.JUMP, hops(companion.getAbilities().flying, wanderTicksLeft)
                && exit != null && companion.horizontalCollision);
    }

    /** 挣脱的这一刻按不按跳:走着的身体每五刻跳一下翻过台沿;飞着的身体从不按(两下就是关掉飞行的双击)。 */
    static boolean hops(boolean flying, int wanderTicksLeft) {
        return !flying && wanderTicksLeft % 5 == 0;
    }
}
