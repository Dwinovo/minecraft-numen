package com.dwinovo.numen.plugins.minecraft.task.base;

import com.dwinovo.numen.plugins.minecraft.FailureType;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.permission.Listing;
import com.dwinovo.numen.api.sdk.Call;
import com.dwinovo.numen.api.sdk.EntityRef;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import java.util.Locale;

/**
 * A cheap, side-effect-free "can this task even begin?" gate, checked once before any body is driven: by
 * {@link AbstractCompanionTask#prepare} before the work is accepted (a failure is the call's error result, with no
 * task id), or by {@link AbstractCompanionTask#start} when nothing prepared the task (a synchronous action, a child
 * sub-goal).
 *
 * <p>Preconditions replace the ad-hoc fail-fast blocks each concrete task used to
 * open with (e.g. {@code BuildCompanionTask} rejecting an occupied target with
 * replacement off). Expressing them as a small ordered list keeps the "why can't I start"
 * diagnosis uniform: the FIRST precondition that reports a {@link Failure} decides
 * the refusal (or the task's terminal result), carrying both a model-facing message and a
 * {@link FailureType} the reactive layer can branch on.
 *
 * <p>A precondition is a PREREQUISITE check — the kinds of failure it emits
 * ({@link FailureType#NO_MATERIAL}, …) are exactly
 * the "kick back to the LLM" categories: the deterministic layer must not silently
 * acquire what's missing, it reports and stops.
 */
public interface Precondition {

    /**
     * Evaluate the gate.
     *
     * @return {@code null} when satisfied (the task may start); otherwise the
     *         {@link Failure} to report as the task's terminal result.
     */
    Failure check();

    /** 走路的一趟从脚下起走:坐着任何载具都先下来({@link #sitting})。 */
    static Precondition onFoot(NumenPlayer player) {
        return () -> player.getVehicle() == null ? null : sitting(player, null);
    }

    /**
     * 坐着一件这一趟驾驭不了的载具:走路的一趟从不自己下车,下车是她的决定,下一步是 {@code minecraft.dismount()}。
     *
     * @param why 为什么驾驭不了,接在"我坐在 X 里"后面;null 是"走路驾驭不了它"
     */
    static Failure sitting(NumenPlayer player, String why) {
        String what = BuiltInRegistries.ENTITY_TYPE.getKey(player.getVehicle().getType()).getPath();
        return new Failure("I am sitting in the " + what + (why == null ? ", which a walk can't steer" : ", " + why)
                + ": `minecraft.dismount()` steps off, then I go on from the ground", FailureType.UNKNOWN,
                "minecraft.dismount()");
    }

    /**
     * 走到离一格几格以内,手就一定够得着它:她脚下那一格与它的直线距离不超过这么多时,眼睛到它都在鼠标点得到的范围里。比走到跟前
     * ({@code Arrival.BESIDE})远,高处的箱子站在底下就够得着,不用为它垫脚。
     */
    int CLOSE = 4;

    /**
     * {@code cell} 这一格够不着时的失败;够得着是 null。判据是鼠标按下去时问的同一个
     * ({@link com.dwinovo.numen.api.entity.Mouse#reaches(BlockPos)})。只说坐标、不说那里是什么方块:远处的区块多半没加载,
     * 为一句话去读它会当场把区块加载出来。
     */
    static Failure outOfReach(NumenPlayer player, BlockPos cell) {
        return player.mouse().reaches(cell) ? null
                : tooFar(player, Listing.coords(cell), Vec3.atCenterOf(cell), Call.of("minecraft.walk", cell, CLOSE));
    }

    /** 同上,对一只实体:判据是 {@link com.dwinovo.numen.api.entity.Mouse#reaches(Entity)}。 */
    static Failure outOfReach(NumenPlayer player, Entity entity) {
        EntityRef ref = EntityRef.of(entity);
        return player.mouse().reaches(entity) ? null
                : tooFar(player, ref.toString(), entity.position(), Call.of("minecraft.walk", ref));
    }

    /** 只说离多远、够不着,不说"什么都没做":按住不放的那种点,按过几下之后目标也可能走开。 */
    private static Failure tooFar(NumenPlayer player, String what, Vec3 at, String walk) {
        return new Failure(what + " is " + String.format(Locale.ROOT, "%.1f", player.position().distanceTo(at))
                + " blocks away — out of reach from where you stand; walk there first, then call this again",
                FailureType.OUT_OF_REACH, walk);
    }

    /**
     * A precondition's verdict when it is NOT satisfied.
     *
     * @param hint 能照抄的下一步(走过去的那一行);没有为 null
     */
    record Failure(String message, FailureType type, String hint) {

        public Failure(String message, FailureType type) {
            this(message, type, null);
        }
    }
}
