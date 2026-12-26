package com.dwinovo.numen.plugins.minecraft.protect;

import com.dwinovo.numen.api.NumenApi;
import com.dwinovo.numen.api.Questions;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.permission.Action;
import com.dwinovo.numen.api.permission.Answer;
import com.dwinovo.numen.api.permission.Answerer;
import com.dwinovo.numen.api.permission.Facts;
import com.dwinovo.numen.permission.Verb;
import com.dwinovo.numen.plugins.minecraft.Constants;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

/** 规划和每次实际动手都走权限层。每一份裁决只读对应维度的冻结快照。 */
public final class HomeProtection implements Answerer {

    static final String KEY = "numen_minecraft.protect.";
    private final ProtectedZone.Snapshot zones;

    HomeProtection(ProtectedZone.Snapshot zones) {
        this.zones = zones;
    }

    public static void install(NumenApi numen) {
        numen.answer(Questions.PERMIT, "protected_zones", new HomeProtection(ProtectedZone.Snapshot.EMPTY));
        numen.command(ProtectCommands.verb());
    }

    @Override
    public Answerer snapshot(NumenPlayer companion) {
        try {
            return new HomeProtection(ProtectedZoneRegistry.get(companion.getServer())
                    .snapshotFor(companion.level().dimension()));
        } catch (RuntimeException ex) {
            // 问题分发器会隔离抛异常的回答者。不能让存档异常把禁令也一并跳过。
            Constants.LOG.error("[numen-protect] Could not read protected areas, blocking terrain changes", ex);
            return new HomeProtection(null);
        }
    }

    @Override
    public Answer answer(Action action, Facts facts) {
        if (action.kind() != Verb.BREAK && action.kind() != Verb.PLACE) return Answer.ABSTAIN;
        BlockPos p = action.pos();
        if (zones == null || p == null) return unavailable();
        try {
            int x = p.getX(), y = p.getY(), z = p.getZ();
            boolean protectedCell = action.kind() == Verb.PLACE ? zones.blocksPlacement(x, y, z)
                    : zones.blocksAutonomousBreak(x, y, z, action.state());
            return protectedCell ? denied() : Answer.ABSTAIN;
        } catch (RuntimeException ex) {
            Constants.LOG.error("[numen-protect] Cannot check protected cell {}", p, ex);
            return unavailable();
        }
    }

    private static Answer unavailable() {
        return Answer.deny("protected area information is unavailable", Component.translatable(KEY + "unavailable"));
    }

    private static Answer denied() {
        return Answer.deny("the cell is in a protected area", Component.translatable(KEY + "denied"));
    }
}
