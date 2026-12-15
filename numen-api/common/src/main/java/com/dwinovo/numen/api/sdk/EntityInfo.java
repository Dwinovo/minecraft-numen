package com.dwinovo.numen.api.sdk;

import com.dwinovo.numen.api.describe.Subject;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import java.util.Map;
import java.util.Optional;

/**
 * 一只实体,脚本里的类 {@code Entity}。要一只实体的参数收下它就是它({@link EntityRef} 认它的 {@code id}),要一格的参数收下它就是它
 * 脚下那一格。只有指认用的几项;细看一只时问一圈({@code Questions.ENTITY})得到的字段摊在同一层({@link #asked}),
 * 签名里多出的字段由登记着的回答者声明。
 */
@Doc("An entity near you. A close look at one (minecraft.scan.entity, minecraft.status.self) adds what is known about it, "
        + "as fields of the same table: health, effects, a villager's profession; each is there only when it applies.")
public record EntityInfo(
        @Doc("Its id, kind@code like zombie@3f9a1c (player@ab12cd for a player, whose name is in name), which every function that takes "
                + "an entity accepts (or pass the whole Entity). The code is the start "
                + "of its UUID, so it stays the same across restarts.") String id,
        @Doc("Its type id, minecraft:zombie.") String type,
        @Doc("Where it is (decimals).") Vec3 pos,
        @Doc("Its name, when it has one.") Optional<String> name,
        @Doc("hostile, passive, player or item.") Optional<String> category,
        @Doc("Blocks from you.") Optional<Double> distance,
        @Doc("Whose it is, for a tamed one: you, your owner, or another player's name.") Optional<String> owner,
        @Flatten @Asked(Subject.ENTITY) Map<String, Object> asked)
        implements Seen {

    /** 一只实体的编号、种类、位置,有名字的带上名字;别的字段由用的一方补({@link #seen}、{@link #answered})。 */
    public static EntityInfo of(Entity entity) {
        String name = EntityLabel.name(entity);
        return new EntityInfo(EntityLabel.of(entity), BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString(),
                entity.position(), name.isEmpty() ? Optional.empty() : Optional.of(name),
                Optional.empty(), Optional.empty(), Optional.empty(), Map.of());
    }

    /** 同一只,补上看到它时的种类、距离与主人。 */
    public EntityInfo seen(Optional<String> category, Optional<Double> distance, Optional<String> owner) {
        return new EntityInfo(id, type, pos, name, category, distance, owner, asked);
    }

    /** 同一只,带上细看它时回答者们说的:字段名到值,摊在同一层。 */
    public EntityInfo answered(Map<String, Object> asked) {
        return new EntityInfo(id, type, pos, name, category, distance, owner, asked);
    }
}
