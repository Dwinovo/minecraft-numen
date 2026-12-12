package com.dwinovo.numen.plugins.minecraft.describe;

import com.dwinovo.numen.api.NumenApi;
import com.dwinovo.numen.api.Questions;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

/**
 * 原版里"这只实体叫什么"的回答者:{@code player} 说玩家的名字(同伴也是玩家),{@code name_tag} 说命名牌起的名字(继承原版自定义名的
 * 模组实体也在内,车万女仆的名字就是这一个)。经插件的门登记({@link #install}),和模组的回答者同一个写法。
 *
 * <p>只陈述事实:名字不是身份,重不重名、拿它做什么是问的一方的事。
 */
public final class VanillaNames {

    private VanillaNames() {}

    public static void install(NumenApi numen) {
        numen.answer(Questions.ENTITY_NAME, "player", VanillaNames::player);
        numen.answer(Questions.ENTITY_NAME, "name_tag", VanillaNames::nameTag);
    }

    /** 玩家的名字;不是玩家为 null。 */
    static String player(Entity entity) {
        return entity instanceof Player player ? player.getGameProfile().getName() : null;
    }

    /** 命名牌(或别的办法)给这只实体起的自定义名;没起过为 null。 */
    static String nameTag(Entity entity) {
        return entity.hasCustomName() ? entity.getCustomName().getString() : null;
    }
}
