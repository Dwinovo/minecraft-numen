package com.dwinovo.numen.api.sdk;

import net.minecraft.world.entity.Entity;

/**
 * "这只实体叫什么"的一个回答者:只说它认得的那一类实体。叫得出名字就交回那个名字;不认得这只实体、它没有名字,交回 null。
 * 原版的回答(玩家的名字、命名牌起的名字)由 Numen 登记;你的模组的实体另有自己的名字(不走原版的自定义名),登记在这里。
 *
 * <pre>{@code
 * numen.answer(Questions.ENTITY_NAME, "my_npcs", entity ->
 *         entity instanceof MyNpc npc ? npc.callName() : null);
 * }</pre>
 *
 * <p>规矩:名字是给模型和人读的,不是身份——可以重名、可以改,指认只认 {@link EntityLabel#of}。别的回答者说了什么你看不到,
 * 回答之间不讲先后;几个回答者说的不是同一个名字时都写上({@link EntityLabel#name})。抛了异常只丢你这一条、记进日志。不改世界,
 * 不做慢事:她每轮看四周时对身边每只实体都问一遍。
 *
 * <p>线程:在服务端主线程上被叫,实体是活的。
 */
@FunctionalInterface
public interface EntityName {

    /**
     * @return 这只实体的名字;不认得、没有名字为 null
     */
    String name(Entity entity);
}
