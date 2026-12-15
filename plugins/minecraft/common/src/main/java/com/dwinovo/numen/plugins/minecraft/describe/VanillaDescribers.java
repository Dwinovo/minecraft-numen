package com.dwinovo.numen.plugins.minecraft.describe;

import com.dwinovo.numen.api.NumenApi;

/**
 * 原版里"这是什么"的回答者装在哪:方块({@link BlockDescribers})、实体({@link EntityDescribers})、物品({@link ItemDescribers})
 * 各一处,经插件的门登记,和模组的回答者同一个写法。每个回答者声明它负责的字段(名字、类型、说明),一个字段只在一处——
 * 某一件事要有新的字段,是在对应的那一处加一个回答者。
 */
public final class VanillaDescribers {

    private VanillaDescribers() {}

    public static void install(NumenApi numen) {
        BlockDescribers.install(numen);
        EntityDescribers.install(numen);
        ItemDescribers.install(numen);
    }
}
