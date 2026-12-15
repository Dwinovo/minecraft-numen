package com.dwinovo.numen.api.describe;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.sdk.Codec;
import com.dwinovo.numen.api.sdk.Countdowns;
import com.dwinovo.numen.api.sdk.LuaCodecs;
import com.dwinovo.numen.script.ScriptType;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiFunction;

/**
 * "这是什么"的一个回答者:声明它负责的几个字段(名字、类型、一句英文说明),再说怎么读。登记在 {@link com.dwinovo.numen.api.Questions#BLOCK}、
 * {@link com.dwinovo.numen.api.Questions#ENTITY}、{@link com.dwinovo.numen.api.Questions#ITEM} 之一下
 * ({@code numen.answer(Questions.ENTITY, "mana", describer)}),它说的字段摊在结果里和指认用的几项同一层:
 * {@code minecraft.scan.entity(x).mana}。签名里这个类也多出这几个字段,说明就是声明里写的。
 *
 * <h2>两种写法,登记之后分不出</h2>
 * <b>record</b>({@link #of}):组件就是字段,{@code @Doc} 是说明,{@code Optional} 的组件是"这一个目标没有这一项";读的办法交回这个 record,
 * 不认得这个目标就交回 null。写法与编码和 API 的参数、返回是同一套(字段名从驼峰换成下划线)。
 *
 * <pre>{@code
 * record Mana(@Doc("Magic points left.") double mana, @Doc("The most it holds.") double maxMana) {}
 *
 * numen.answer(Questions.ENTITY, "mymod_mana", Describer.of("mymod", Mana.class, (her, entity) ->
 *         entity instanceof MyMage mage ? new Mana(mage.mana(), mage.maxMana()) : null));
 * }</pre>
 *
 * <b>构建器</b>({@link #builder}):没有 Java 类可读的地方(脚本写的插件)逐个字段声明,读的办法交回字段名到值的表。
 *
 * <h2>规矩</h2>
 * 一个字段只有一个主人:同一道题里别的回答者已经声明的字段名、出题的一方占着的指认用的名字(实体的 {@code id}、{@code pos},物品的
 * {@code item}、{@code count}……),登记就是错;模组的字段带自己的前缀({@code irons_mana})。字段的值是脚本的普通值:字符串、数、布尔、
 * 列表、名字到值的表,可以套着。只说事实;不判能不能做(那是权限层的事);不改世界、不动她的身体。别的回答者说了什么你看不到,
 * 回答之间不讲先后。抛了异常只丢你这一条、记进日志,别的回答照常。在服务端主线程上被叫,她每细看一次就问一次(物品是清单里的每一种、
 * 回执里写到的每一叠都问),别在这里做慢事。
 *
 * @param <T> 看的是什么:一格方块({@link net.minecraft.core.BlockPos})、一只实体({@link net.minecraft.world.entity.Entity})、
 *            一叠物品({@link net.minecraft.world.item.ItemStack})
 */
public final class Describer<T> {

    /** 一个声明了的字段。 */
    public record Field(String name, ScriptType type, String doc) {}

    /** 读一个目标,交回声明的 record;不认得它是 null。 */
    @FunctionalInterface
    public interface Reader<T, R extends Record> {
        R read(NumenPlayer her, T target);
    }

    /** 读一个目标,交回字段名到值的表;不认得它、没什么可说是 null 或空表。 */
    @FunctionalInterface
    public interface Values<T> {
        Map<String, Object> read(NumenPlayer her, T target);
    }

    private final List<Field> fields;
    private final boolean everyTurn;
    /** 目标与她到"字段名到脚本的值":没有的字段不在表里。 */
    private final BiFunction<NumenPlayer, T, Map<String, Object>> reader;

    private Describer(List<Field> fields, boolean everyTurn, BiFunction<NumenPlayer, T, Map<String, Object>> reader) {
        this.fields = List.copyOf(fields);
        this.everyTurn = everyTurn;
        this.reader = reader;
    }

    /**
     * 一个 record 声明字段的回答者。
     *
     * @param namespace 你的名字空间:字段里用到的 record 在签名里的类名带它({@code mymod.Spell})
     * @param fields    组件就是字段的 record
     */
    public static <T, R extends Record> Describer<T> of(String namespace, Class<R> fields, Reader<T, R> reader) {
        Objects.requireNonNull(reader, "reader");
        LuaCodecs.RecordFields<R> declared = LuaCodecs.fieldsOf(fields, namespace);
        List<Field> list = new ArrayList<>();
        for (ScriptType.Field f : declared.declared()) {
            list.add(new Field(f.name(), f.type(), f.doc()));
        }
        return new Describer<>(list, false, (her, target) -> {
            R said = reader.read(her, target);
            return said == null ? Map.of() : declared.write(said);
        });
    }

    /** 逐个字段声明的写法,给没有 Java 类可读的地方。 */
    public static <T> Builder<T> builder() {
        return new Builder<>();
    }

    /** 每一轮都给她看这个回答者说的字段(她自己的血量、饥饿)。默认只在有人问到时才问。 */
    public Describer<T> everyTurn() {
        return new Describer<>(fields, true, reader);
    }

    /** 声明的字段,按声明的先后。 */
    public List<Field> fields() {
        return fields;
    }

    /** 声明的字段名。 */
    public Set<String> names() {
        Set<String> out = new LinkedHashSet<>();
        fields.forEach(f -> out.add(f.name()));
        return out;
    }

    /** 是不是每一轮都给她看。 */
    public boolean isEveryTurn() {
        return everyTurn;
    }

    /**
     * 问它这个目标:它说的字段写成脚本的值,字段名到值;不认得它、没话说是空表。字段里有写不成脚本的值(回答者的毛病)会抛。
     * 只说声明过的字段:声明之外的字段是回答者的毛病,当场抛。
     */
    public Map<String, Object> describe(NumenPlayer her, T target) {
        Map<String, Object> said = reader.apply(her, target);
        if (said == null || said.isEmpty()) {
            return Map.of();
        }
        for (String name : said.keySet()) {
            if (fields.stream().noneMatch(f -> f.name().equals(name))) {
                throw new IllegalStateException("it says '" + name + "', which it did not declare; it declares "
                        + names());
            }
        }
        return said;
    }

    /** {@link #builder} 的构建器。 */
    public static final class Builder<T> {

        private final List<Field> fields = new ArrayList<>();
        /** 值是剩下的刻数、写成整秒的字段名({@link #countdownField})。 */
        private final Set<String> countdown = new LinkedHashSet<>();
        private boolean everyTurn;

        private Builder() {}

        /** 声明一个字段:名字、类型({@link LuaCodecs#of}:{@code LuaCodecs.of(String.class, "mymod")})、一句英文说明。 */
        public Builder<T> field(String name, Codec<?> type, String doc) {
            fields.add(new Field(name, type.type(), doc));
            return this;
        }

        /** 声明一个逐刻在变的字段(效果还剩多久):读的办法交的是剩下的刻数({@code Integer}),写进结果的是整秒({@link Countdowns#seconds})。 */
        public Builder<T> countdownField(String name, Codec<?> type, String doc) {
            fields.add(new Field(name, type.type(), doc));
            countdown.add(name);
            return this;
        }

        /** 每一轮都给她看。 */
        public Builder<T> everyTurn() {
            this.everyTurn = true;
            return this;
        }

        /** 怎么读;最后一句。要字段有固定的先后就交回 {@link java.util.LinkedHashMap},否则按字段名排。 */
        public Describer<T> read(Values<T> values) {
            Objects.requireNonNull(values, "values");
            return new Describer<>(fields, everyTurn, (her, target) -> {
                Map<String, Object> said = values.read(her, target);
                if (said == null || said.isEmpty()) {
                    return Map.of();
                }
                if (!countdown.isEmpty()) {
                    said = new java.util.LinkedHashMap<>(said);
                    said.replaceAll((name, value) -> countdown.contains(name) && value != null
                            ? Countdowns.seconds(((Number) value).intValue()) : value);
                }
                @SuppressWarnings("unchecked")
                Map<String, Object> encoded = (Map<String, Object>) LuaCodecs.encode(said);
                return encoded;
            });
        }
    }
}
