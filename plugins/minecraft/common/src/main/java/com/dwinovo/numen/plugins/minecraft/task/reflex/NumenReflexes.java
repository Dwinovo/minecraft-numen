package com.dwinovo.numen.plugins.minecraft.task.reflex;

import java.util.Map;

import com.dwinovo.numen.plugins.minecraft.NumenContent;
import com.dwinovo.numen.api.agent.inbox.EventTypes;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.reflex.Reflex;
import com.dwinovo.numen.api.task.reflex.ReflexRegistry;

import com.dwinovo.numen.plugins.minecraft.task.chain.MLGChain;
import com.dwinovo.numen.plugins.minecraft.task.chain.MobDefenseChain;
import com.dwinovo.numen.plugins.minecraft.task.chain.UnstuckChain;

/**
 * Numen's reflex roster: the four survival chains, which implement
 * {@link Reflex} themselves, registered once at {@code NumenContent.init}. The chain instances enlisted here
 * are roster representatives only (id/describe are constants); the live,
 * per-companion chain instances stay inside each {@code CompanionBrain}.
 */
public final class NumenReflexes {

    private NumenReflexes() {}

    /**
     * 本能碰上要她当场决定的险情(例如被封死在水下找不到出口):{@code reflex} 事件标成急件,立刻叫醒她。
     * 本能做完一件事的账不走这里,见 {@code ReflexAccount}。
     */
    public static void alert(NumenPlayer companion, Reflex reflex, String text) {
        NumenContent.api().emit(companion, EventTypes.REFLEX, Map.of("reflex", reflex.id()), text, true);
    }

    public static void registerAll() {
        ReflexRegistry.register(new MLGChain());
        ReflexRegistry.register(new com.dwinovo.numen.plugins.minecraft.task.chain.BreathChain());
        ReflexRegistry.register(new MobDefenseChain());
        ReflexRegistry.register(new UnstuckChain());
    }
}
