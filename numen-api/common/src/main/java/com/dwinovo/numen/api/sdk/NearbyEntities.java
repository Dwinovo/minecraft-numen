package com.dwinovo.numen.api.sdk;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Enemy;

import java.util.List;
import java.util.function.Predicate;

/**
 * "她身边半径 r 内的实体",全仓按范围找实体都从这里问。
 *
 * <p>半径就是离她的距离:先拿外接的方盒向世界要候选(实体分区只认盒子),再按距离滤掉盒角——
 * 方盒的角离她有 r·√3 远,只拿盒子当半径,说好的 16 格实际够到 27 格外。工具对模型说的是半径,
 * 回来的就得是半径以内的。
 */
public final class NearbyEntities {

    /**
     * 她"身边"有多大:{@code <runtime_state>} 的附近栏列到这个半径,防御本能看危险也以它为界。不看视线——墙后面的东西也算身边。
     */
    public static final double RADIUS = 16.0;

    private NearbyEntities() {}

    /** {@code self} 半径 {@code radius} 格以内(按两者位置的距离)、类型为 {@code type} 且满足 {@code filter} 的实体,不含她自己。 */
    public static <T extends Entity> List<T> within(Entity self, double radius, Class<T> type,
                                                    Predicate<? super T> filter) {
        double radiusSqr = radius * radius;
        return self.level().getEntitiesOfClass(type, self.getBoundingBox().inflate(radius),
                e -> e != self && self.distanceToSqr(e) <= radiusSqr && filter.test(e));
    }

    /**
     * 这一只算不算敌对生物,全仓都问这里:附近栏的先后、列实体时的类别、战斗与逃跑防着谁。
     *
     * <p>看的是原版的标记接口 {@link Enemy},<b>不是 {@code Monster}</b>:史莱姆、恶魂、幻翼、疣猪兽都不继承 {@code Monster},
     * 只实现 {@code Enemy}。它说的是天生敌对,不管它此刻有没有盯上谁。
     */
    public static boolean hostile(Entity entity) {
        return entity instanceof Enemy;
    }
}
