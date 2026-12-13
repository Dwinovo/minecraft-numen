package com.dwinovo.numen.api.entity;

import com.dwinovo.numen.api.agent.scope.Handle;
import net.minecraft.server.MinecraftServer;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 同伴设置的登记表与读写口:声明来自插件({@code NumenApi#companionOption},撤回只撤这一条),每只同伴选了哪一项记在名册里
 * ({@link CompanionRegistry#setOption}),所以跟着她过重启、重生与下线。没选过的按声明里的默认。线程:任何线程。
 */
public final class CompanionOptions {

    private static final List<CompanionOption> DECLARED = new CopyOnWriteArrayList<>();

    private CompanionOptions() {}

    /** 登记一项设置。<b>Numen API 内部调用</b>,插件经 {@code NumenApi#companionOption}。 */
    public static Handle declare(CompanionOption option) {
        synchronized (DECLARED) {
            if (find(option.id()) != null) {
                throw new IllegalArgumentException("companion option is already declared: " + option.id());
            }
            DECLARED.add(option);
        }
        return Handle.once(() -> DECLARED.removeIf(o -> o == option));
    }

    /** 声明过的设置,按登记顺序。 */
    public static List<CompanionOption> declared() {
        return List.copyOf(DECLARED);
    }

    /** 这个标识的设置;没声明过是 null。 */
    public static CompanionOption find(String optionId) {
        for (CompanionOption option : DECLARED) {
            if (option.id().equals(optionId)) {
                return option;
            }
        }
        return null;
    }

    /**
     * 她这项设置现在选的是哪一项的标识:选过且那一项还在声明里就是它,否则是声明的默认。
     *
     * @throws IllegalArgumentException 没声明过这项设置
     */
    public static String choice(MinecraftServer server, UUID companion, String optionId) {
        CompanionOption option = require(optionId);
        String picked = CompanionRegistry.get(server).optionOf(companion, optionId);
        return picked != null && option.offers(picked) ? picked : option.fallback();
    }

    /** 同上,问她的身体。 */
    public static String choice(NumenPlayer body, String optionId) {
        return choice(body.level().getServer(), body.getUUID(), optionId);
    }

    /** 给她选定一项;没声明过这项设置、或它没有这个选项就什么也不改并返回 false。 */
    public static boolean set(MinecraftServer server, UUID companion, String optionId, String choiceId) {
        CompanionOption option = find(optionId);
        if (option == null || !option.offers(choiceId)) {
            return false;
        }
        CompanionRegistry.get(server).setOption(companion, optionId, choiceId);
        return true;
    }

    private static CompanionOption require(String optionId) {
        CompanionOption option = find(optionId);
        if (option == null) {
            throw new IllegalArgumentException("companion option is not declared: " + optionId);
        }
        return option;
    }
}
