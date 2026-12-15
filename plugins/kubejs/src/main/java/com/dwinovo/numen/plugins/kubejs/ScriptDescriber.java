package com.dwinovo.numen.plugins.kubejs;

import com.dwinovo.numen.api.describe.Describer;
import com.dwinovo.numen.api.entity.NumenPlayer;
import dev.latvian.mods.rhino.util.HideFromJS;
import net.minecraft.world.entity.Entity;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 脚本里声明的"这只实体怎么样"的一个回答者({@code Questions.ENTITY}):负责哪几个字段(名字、类型、一句说明)、要不要每一轮都给她看、
 * 怎么读。登记之后它说的字段摊在每只实体的结果里({@code minecraft.entity(x).mymod_mana}),她自己的每一轮状态
 * ({@code <state>})里也有({@code everyTurn()} 的话)。每个方法返回自己。
 *
 * <pre>{@code
 * plugin.describeEntity('mana', describer => describer
 *     .field('mymod_mana', 'number', 'Magic points left.')
 *     .field('mymod_max_mana', 'number', 'The most it holds.')
 *     .everyTurn()
 *     .read((body, entity) => entity.isPlayer() ? {mymod_mana: 4.5, mymod_max_mana: 10} : null))
 * }</pre>
 *
 * 一个字段名只有一个主人:字段名带自己的前缀({@code mymod_mana}),不能是别的回答者已经声明的、或出题一方占着的({@code id}、{@code pos}……)。
 */
public final class ScriptDescriber {

    /** 读一只实体:交回字段名到值的表;不认得它、没话说交回 {@code null}。 */
    @FunctionalInterface
    public interface Read {
        Object run(NumenPlayer body, Entity entity);
    }

    private final String namespace;
    private final Describer.Builder<Entity> builder = Describer.builder();
    /** 声明了的字段的类型:读出来的值先落成这个类型认的 Java 类型(脚本的数都是 double)。 */
    private final Map<String, ValueType> types = new LinkedHashMap<>();
    private boolean everyTurn;
    private Read read;

    ScriptDescriber(String namespace) {
        this.namespace = namespace;
    }

    /**
     * 声明一个字段。
     *
     * @param type 类型名,同函数的参数({@link ValueType}):{@code string}、{@code integer}、{@code number}、{@code boolean}……
     * @throws IllegalArgumentException 没有这个类型名、说明是空的
     */
    public ScriptDescriber field(String name, String type, String doc) {
        ValueType parsed = declare(name, type, doc);
        builder.field(name, parsed.codec(), doc);
        return this;
    }

    /**
     * 声明一个逐刻在变的字段(冷却还剩多久):{@code read} 交的是<b>剩下的刻数</b>,她读到的是整秒。类型是 {@code integer}。
     */
    public ScriptDescriber countdownField(String name, String doc) {
        ValueType parsed = declare(name, "integer", doc);
        builder.countdownField(name, parsed.codec(), doc);
        return this;
    }

    /** 每一轮都给她看这个回答者说的字段(她自己的血量、饥饿那样)。不写,只在有人问到这只实体时才问。 */
    public ScriptDescriber everyTurn() {
        this.everyTurn = true;
        return this;
    }

    /** 怎么读:{@code (body, entity) => {字段名: 值}};只说声明过的字段。 */
    public ScriptDescriber read(Read run) {
        this.read = run;
        return this;
    }

    private ValueType declare(String name, String type, String doc) {
        if (doc == null || doc.isBlank()) {
            throw new IllegalArgumentException("the field '" + name + "' needs a description: the model reads it");
        }
        ValueType parsed = ValueType.parse(type, namespace);
        types.put(name, parsed);
        return parsed;
    }

    /**
     * @throws IllegalArgumentException 缺了必须写的:字段、怎么读
     */
    @HideFromJS
    Describer<Entity> build() {
        if (types.isEmpty()) {
            throw new IllegalArgumentException("a describer needs at least one field(name, type, description)");
        }
        if (read == null) {
            throw new IllegalArgumentException("a describer needs read((body, entity) => {field: value})");
        }
        Read reading = read;
        Describer<Entity> built = builder.read((body, entity) -> {
            Object said = reading.run(body, entity);
            if (!(said instanceof Map<?, ?> table)) {
                return null;
            }
            Map<String, Object> out = new LinkedHashMap<>();
            table.forEach((key, value) -> {
                ValueType type = types.get(String.valueOf(key));
                out.put(String.valueOf(key), type == null ? value : type.coerce().apply(value));
            });
            return out;
        });
        return everyTurn ? built.everyTurn() : built;
    }
}
