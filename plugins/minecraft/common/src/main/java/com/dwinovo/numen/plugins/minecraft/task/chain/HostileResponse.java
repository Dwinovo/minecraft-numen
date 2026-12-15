package com.dwinovo.numen.plugins.minecraft.task.chain;

import com.dwinovo.numen.api.entity.CompanionOption;
import com.dwinovo.numen.api.entity.CompanionOptions;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.plugins.minecraft.Constants;

import java.util.List;
import java.util.Locale;

/**
 * 敌对生物逼近她时,她的身体怎么办:主人在她的设置里单选({@link #OPTION}),每次一场应对要开始时读一次。
 */
public enum HostileResponse {
    /** 还手:无差别打到没人再追她(默认)。 */
    FIGHT,
    /** 不动:身体不接管,挨打照常报给模型。 */
    NOTHING,
    /** 躲避:往远处跑,跑不掉就地还手。 */
    FLEE;

    /** 设置的标识,存档里按它记。 */
    public static final String OPTION = Constants.PLUGIN + ".hostile_mobs";

    private static final String KEY = Constants.MOD_ID + ".option.hostile_mobs";

    /** 选项的标识:枚举名小写,存档、网络与每一轮给模型的 {@code on_hostile_mobs} 都用它。 */
    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** 给插件那扇门的声明。 */
    public static CompanionOption declaration() {
        return new CompanionOption(OPTION, KEY, "sword",
                List.of(FIGHT, NOTHING, FLEE).stream()
                        .map(response -> new CompanionOption.Choice(response.id(), KEY + "." + response.id())).toList(),
                FIGHT.id());
    }

    /** 她这一刻选的。 */
    public static HostileResponse of(NumenPlayer her) {
        return valueOf(CompanionOptions.choice(her, OPTION).toUpperCase(Locale.ROOT));
    }
}
