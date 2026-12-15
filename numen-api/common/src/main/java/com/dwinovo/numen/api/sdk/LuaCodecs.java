package com.dwinovo.numen.api.sdk;

import com.dwinovo.numen.api.agent.scope.Handle;
import com.dwinovo.numen.api.describe.Descriptions;
import com.dwinovo.numen.api.describe.Subject;
import com.dwinovo.numen.script.ScriptEngine;
import com.dwinovo.numen.script.ScriptType;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 脚本的值与 Java 的值怎么互转,只在这里:每种 Java 类型一个 {@link Codec},它同时说出自己在签名里写成什么,所以帮助里的类型与真正
 * 收的、交回的数据是同一个来源。
 *
 * <h2>有哪些</h2>
 * <ul>
 *   <li>字符串、整数、小数、布尔、{@code void};枚举是它的几个小写名字之一;{@link ResourceLocation} 是 id,不写命名空间就是
 *       {@code minecraft:};一种物品、一种方块({@code Item}、{@code Block} 的 Java 类型)是它的 id,认不出的读不成。</li>
 *   <li>位置只有一种写法 {@code Pos}:{@link BlockPos} 是一格(读到小数按所在的一格算,任何带 {@code pos} 的表——方块、实体、掉落物——
 *       放在一格的地方就是它的 {@code pos}),{@link Vec3} 是身体与实体的位置(两位小数)。{@link EntityRef}、{@link StackRef}、
 *       {@link Place}、{@link Target} 各有一种写法,见它们自己。</li>
 *   <li>{@code List<T>}、{@code Map<String, T>};record 是一张表,组件名从驼峰换成下划线就是字段名,{@code Optional} 组件可以没有,
 *       类名是 {@code <名字空间>.<类名>}(第一个用到它的函数的名字空间;{@link #SHARED} 里共用的几种没有名字空间)。</li>
 *   <li>{@code Map<String, Object>} 是一张字段不固定的表({@code table}):值是脚本的普通值——字符串、数、布尔、列表、名字到值的表,
 *       可以套着,照 {@link #encode(Object)} 写。</li>
 *   <li>插件自己的类型:{@code numen.codec(MyThing.class, codec)}。</li>
 * </ul>
 */
public final class LuaCodecs {

    private LuaCodecs() {}

    /** 按 Java 类登记的;record 与枚举用到时才造,也记在这里。 */
    private static final Map<Class<?>, Codec<?>> BY_CLASS = new ConcurrentHashMap<>();
    /** 声明了的类,按名字。 */
    private static final Map<String, ScriptType.Class> CLASSES = new TreeMap<>();
    /** 字段里摊着问一圈得来的字段的类,按名字:它们在签名里多出那道题登记着的回答者声明的字段。 */
    private static final Map<String, Subject> ASKED = new TreeMap<>();
    /** 类名归谁(一个 Java 类型);同一个名字给了两个类型是硬错误。 */
    private static final Map<String, Class<?>> NAMED = new TreeMap<>();

    /** 一张字段不固定的表在签名里的写法。 */
    static final ScriptType TABLE = new ScriptType.Simple("table");

    /**
     * 一张字段不固定的表,值是脚本的普通值(一个回答者说的那几个字段):写回去照 {@link #encode(Object)},里面有写不成脚本的值的东西就抛出。
     * 写在下面的静态块之前:静态块里现造的 record 有字段用它。
     */
    private static final Codec<Map<String, Object>> PLAIN_TABLE = new Codec<>() {
        @Override
        public ScriptType type() {
            return TABLE;
        }

        @Override
        public Map<String, Object> decode(Object given) {
            Map<String, Object> table = table(given);
            if (table == null) {
                throw new BadValue("expected a table; got " + BadValue.given(given));
            }
            return table;
        }

        @Override
        public Object encode(Map<String, Object> map) {
            return LuaCodecs.encode(map);
        }
    };

    // ---- 共用的类 ----

    /** 一个位置(x、y、z),引擎和各插件共用;加减比较与挪动是引擎自带的模块 {@code numen.geometry},每个位置都一样。 */
    public static final ScriptType.Class POS = new ScriptType.Class("Pos",
            "A position. A cell's x, y, z are whole numbers; a body's or an entity's are decimals. Wherever a Pos is "
                    + "taken, anything with a pos field (a Block, an Entity, an Item) goes too, and decimals mean the "
                    + "cell they fall in (rounded down, as Minecraft does). p + q and p - q add and subtract, p == q "
                    + "compares, p:offset(dx, dy, dz) moves it and p:dist(q) measures the distance; numen.geometry.pos(x, y, z) "
                    + "makes one.",
            null, List.of(ScriptType.field("x", ScriptType.NUMBER, null), ScriptType.field("y", ScriptType.NUMBER, null),
                    ScriptType.field("z", ScriptType.NUMBER, null))).methodsIn("numen.geometry");

    /** 失败的调用抛出的错误值。 */
    public static final ScriptType.Class ERROR = new ScriptType.Class("Error",
            "What a failed call raises. local ok, err = pcall(plugin.work.dig, b) catches it; tostring(err) reads it. "
                    + "raise(kind, message, hint) raises one of your own.",
            null, List.of(
                    ScriptType.field("kind", ScriptType.STRING, "bad_argument, no_function, not_found, out_of_reach, "
                            + "no_path, no_material, needs_consent, denied, interrupted, timeout or failed."),
                    ScriptType.field("message", ScriptType.STRING, "What went wrong."),
                    ScriptType.optional("hint", ScriptType.STRING, "A next line to run."),
                    ScriptType.optional("fn", ScriptType.STRING, "The function that failed, such as plugin.work.dig."),
                    ScriptType.optional("data", TABLE, "What the call knew when it failed (the "
                            + "nearest cell out of reach …).")));

    /**
     * 一串格至多几格——一串格(每一格是一个 Block 或 Pos)这个值本身的性质:收一串格的函数(建造)一次最多收这么多,交回一串格的函数一次最多交回这么多,
     * 交回的值才能原样传给收它的函数。一栋正常房子五千到八千格;建造的盘料只盘交来的这一串,拆成几串交就是墙砌好了才发现屋顶的料不够,
     * 所以一栋房子要装得下。
     */
    public static final int MAX_CELLS = 16384;

    static {
        declare(POS, LuaCodecs.class, null);
        declare(ERROR, LuaCodecs.class, null);
        BY_CLASS.put(String.class, Builtin.STRING);
        BY_CLASS.put(Integer.class, Builtin.INTEGER);
        BY_CLASS.put(int.class, Builtin.INTEGER);
        BY_CLASS.put(Long.class, Builtin.LONG);
        BY_CLASS.put(long.class, Builtin.LONG);
        BY_CLASS.put(Double.class, Builtin.DOUBLE);
        BY_CLASS.put(double.class, Builtin.DOUBLE);
        BY_CLASS.put(Boolean.class, Builtin.BOOLEAN);
        BY_CLASS.put(boolean.class, Builtin.BOOLEAN);
        BY_CLASS.put(Void.class, Builtin.NOTHING);
        BY_CLASS.put(void.class, Builtin.NOTHING);
        BY_CLASS.put(ResourceLocation.class, Builtin.ID);
        BY_CLASS.put(net.minecraft.world.item.Item.class, Builtin.ITEM);
        BY_CLASS.put(net.minecraft.world.level.block.Block.class, Builtin.BLOCK);
        BY_CLASS.put(BlockPos.class, Positions.CELL);
        BY_CLASS.put(Vec3.class, Positions.EXACT);
        BY_CLASS.put(EntityRef.class, EntityRef.CODEC);
        BY_CLASS.put(StackRef.class, StackRef.CODEC);
        BY_CLASS.put(Place.class, Place.CODEC);
        BY_CLASS.put(Target.class, Target.CODEC);
        BY_CLASS.put(CellOrEntity.class, CellOrEntity.CODEC);
        BY_CLASS.put(BlockAt.class, record(BlockAt.class, "Block"));
        BY_CLASS.put(EntityInfo.class, record(EntityInfo.class, "Entity"));
        BY_CLASS.put(ItemInfo.class, record(ItemInfo.class, "Item"));
        BY_CLASS.put(StackInfo.class, record(StackInfo.class, "Stack"));
    }

    /** 帮助与系统提示里列出的共用类,按这个顺序:索引里有它们,一组的帮助不再重复。 */
    public static final List<String> SHARED = List.of("Pos", "Block", "Entity", "Item", "Stack", "Error");

    /**
     * 登记一种类型的值转换(插件经 {@code NumenApi.codec} 来)。它声明的类一并登记。
     *
     * @return 撤回它的句柄:撤掉后这个类型没有值转换,它声明的类也一并撤掉
     * @throws IllegalArgumentException 这个类型已经有了,或它声明的类名已经被别的类型占了
     */
    public static synchronized <T> Handle register(Class<T> type, Codec<T> codec) {
        if (BY_CLASS.containsKey(type)) {
            throw new IllegalArgumentException(type.getName() + " already has a codec");
        }
        for (ScriptType.Class c : codec.classes()) {
            declare(c, type, null);
        }
        BY_CLASS.put(type, codec);
        return Handle.once(() -> {
            synchronized (LuaCodecs.class) {
                if (BY_CLASS.get(type) == codec) {
                    BY_CLASS.remove(type);
                    for (ScriptType.Class c : codec.classes()) {
                        NAMED.remove(c.name(), type);
                        CLASSES.remove(c.name(), c);
                    }
                }
            }
        });
    }

    /**
     * 声明一个类;名字已经归了另一个类型是硬错误。
     *
     * @param asked 这个类摊着哪一种东西的问一圈得来的字段;没有是 null
     */
    static synchronized void declare(ScriptType.Class c, Class<?> owner, Subject asked) {
        Class<?> had = NAMED.putIfAbsent(c.name(), owner);
        if (had != null && had != owner) {
            throw new IllegalArgumentException("the Lua class name " + c.name() + " is taken by " + had.getName()
                    + "; " + owner.getName() + " cannot have it too");
        }
        CLASSES.put(c.name(), c);
        if (asked != null) {
            ASKED.put(c.name(), asked);
        }
    }

    /** 此刻声明了的类,按名字;摊着问一圈得来的字段的,带上此刻登记着的回答者声明的字段。 */
    public static synchronized Map<String, ScriptType.Class> classes() {
        Map<String, ScriptType.Class> out = new TreeMap<>();
        CLASSES.forEach((name, c) -> out.put(name, shown(c)));
        return Map.copyOf(out);
    }

    /** 这个名字的类;没有是 null。 */
    public static synchronized ScriptType.Class classNamed(String name) {
        ScriptType.Class c = CLASSES.get(name);
        return c == null ? null : shown(c);
    }

    /** 一个类在签名里的样子:声明的字段,再接上这个类摊着的那道题此刻登记着的回答者声明的字段(都可以没有)。 */
    private static ScriptType.Class shown(ScriptType.Class c) {
        Subject asked = ASKED.get(c.name());
        if (asked == null) {
            return c;
        }
        List<ScriptType.Field> fields = new ArrayList<>(c.fields());
        for (var field : Descriptions.declared(asked.question())) {
            fields.add(ScriptType.optional(field.name(), field.type(), field.doc()));
        }
        return new ScriptType.Class(c.name(), c.doc(), c.parent(), fields, c.items(), c.home());
    }

    /**
     * 一个 record 的组件当作一串字段:名字、类型、说明,和把一个值写成"字段名到脚本的值"的办法({@code Optional} 空的不写)。
     * 它自己不声明成一个类:回答者声明的字段({@link com.dwinovo.numen.api.describe.Describer#of})是别人的类上的字段,里面用到的别的
     * record 才声明成类。
     *
     * @param namespace 里面用到的 record 的类名用哪个名字空间
     */
    public static <R extends Record> RecordFields<R> fieldsOf(Class<R> type, String namespace) {
        return new RecordFields<>(new RecordCodec<>(type, className(type, namespace), false));
    }

    /** {@link #fieldsOf} 的结果。 */
    public static final class RecordFields<R extends Record> {

        private final RecordCodec<R> codec;

        private RecordFields(RecordCodec<R> codec) {
            this.codec = codec;
        }

        public List<ScriptType.Field> declared() {
            return codec.declaredFields();
        }

        /** 写了 {@link Countdown} 的字段名。 */
        public java.util.Set<String> countdown() {
            return codec.countdownNames();
        }

        /** 这个值的各字段写成脚本的值,没有的字段不在表里。 */
        @SuppressWarnings("unchecked")
        public Map<String, Object> write(R value) {
            return (Map<String, Object>) codec.encode(value);
        }
    }

    /** 一张字段不固定的表({@code table}):值是脚本的普通值。代码写的声明({@link FunctionBuilder}、回答者的构建器)用它写这样的参数与字段。 */
    public static Codec<Map<String, Object>> table() {
        return PLAIN_TABLE;
    }

    /** 一串同一种的值({@code T[]})的值转换:代码写的函数描述({@link FunctionBuilder})用它写列表类型的参数与返回。 */
    public static <T> Codec<List<T>> listOf(Codec<T> item) {
        return new ListCodec<>(item);
    }

    /**
     * 这个 Java 类型的值转换:登记了的、内置的,或按它的样子现造(record、枚举、{@code List}、{@code Map<String, T>})。
     *
     * @param namespace 现造 record 时它的类名用哪个名字空间
     * @throws IllegalArgumentException 这种类型没有值转换({@code Optional} 只能是 record 的组件)
     */
    public static Codec<?> of(Type type, String namespace) {
        if (type instanceof Class<?> c) {
            Codec<?> known = BY_CLASS.get(c);
            if (known != null) {
                return known;
            }
            if (c.isEnum()) {
                return BY_CLASS.computeIfAbsent(c, LuaCodecs::enumCodec);
            }
            if ((c.isSealed() && c.isInterface()) || c.isRecord()) {
                // 现造时会为它的字段(或允许的几种)再找值转换:不能放在 computeIfAbsent 里递归
                synchronized (LuaCodecs.class) {
                    Codec<?> made = BY_CLASS.get(c);
                    if (made == null) {
                        made = c.isRecord() ? record(c.asSubclass(Record.class), className(c, namespace))
                                : new SealedCodec(c, namespace);
                        BY_CLASS.put(c, made);
                    }
                    return made;
                }
            }
        }
        if (type instanceof ParameterizedType p && p.getRawType() instanceof Class<?> raw) {
            Type[] args = p.getActualTypeArguments();
            if (raw == List.class) {
                return new ListCodec<>(of(args[0], namespace));
            }
            if (raw == Map.class && args[0] == String.class) {
                return args[1] == Object.class ? PLAIN_TABLE : new MapCodec<>(of(args[1], namespace));
            }
            if (raw == Optional.class) {
                throw new IllegalArgumentException("Optional is only for a record component (an option, or a field "
                        + "that may be missing), not " + type.getTypeName());
            }
        }
        throw new IllegalArgumentException("no codec for " + type.getTypeName() + ": use a record, an enum, a "
                + "List or Map<String, …> of such, a built-in value, or register one with numen.codec");
    }

    /**
     * 一个 record 在签名里的类名:引擎自己的不带前缀(和 {@code Pos}、{@code Block} 一样),插件的带它的名字空间({@code tlm.Maid}),
     * 两个插件各有一个 {@code Machine} 也不相撞。
     */
    private static String className(Class<?> c, String namespace) {
        return namespace.equals("numen") ? c.getSimpleName() : namespace + "." + c.getSimpleName();
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Codec<?> enumCodec(Class<?> c) {
        return new EnumCodec(c);
    }

    private static <R extends Record> RecordCodec<R> record(Class<R> type, String name) {
        return new RecordCodec<>(type, name);
    }

    /**
     * 一个 Java 值写成脚本的值,按它的运行期类型找值转换:字符串、数、布尔、枚举、列表、名字到值的表原样往里走,别的用它登记了的
     * 那一个。错误值的 {@code data} 与提示里写的调用({@link Call#of})经这里。
     *
     * @throws IllegalStateException 这个类型还没有值转换(没有函数用过它,也没登记)
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static Object encode(Object value) {
        if (value == null) {
            return null;
        } else if (value instanceof String s) {
            return s;
        } else if (value instanceof Boolean b) {
            return b;
        } else if (value instanceof Double d) {
            return d;
        } else if (value instanceof Float f) {
            return (double) f;
        } else if (value instanceof Number n) {
            return n.longValue();
        } else if (value instanceof Enum<?> e) {
            return e.name().toLowerCase(Locale.ROOT);
        } else if (value instanceof com.dwinovo.numen.script.JsonValues.Folded f) {
            return f;
        } else if (value instanceof List<?> list) {
            List<Object> out = new ArrayList<>(list.size());
            list.forEach(v -> out.add(encode(v)));
            return out;
        } else if (value instanceof Map<?, ?> map) {
            // 自己有先后的表(LinkedHashMap、SortedMap)照它的先后;没有的(Map.of、HashMap)按键排:同一个值每次写成同一行字
            Map<String, Object> out = map instanceof LinkedHashMap<?, ?> || map instanceof java.util.SortedMap<?, ?>
                    ? new LinkedHashMap<>() : new java.util.TreeMap<>();
            map.forEach((k, v) -> out.put(String.valueOf(k), encode(v)));
            return out;
        } else {
            // 按它的类往上找:一格的可变子类(BlockPos.MutableBlockPos)写起来和一格一样
            Codec codec = null;
            for (Class<?> c = value.getClass(); codec == null && c != null; c = c.getSuperclass()) {
                codec = BY_CLASS.get(c);
            }
            if (codec == null) {
                throw new IllegalStateException(value.getClass().getName() + " has no codec yet: return it from "
                        + "an API function or register one with numen.codec");
            }
            return codec.encode(value);
        }
    }

    /** 一个 Java 值写成的字面量({@code {x = 1, y = 2, z = 3}}):报错、提示里写一个值经这里。 */
    public static String literal(Object value) {
        return ScriptEngine.IN_USE.value(encode(value));
    }

    /** 驼峰写成下划线:{@code maxHp} 是 {@code max_hp}。 */
    static String snake(String camel) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < camel.length(); i++) {
            char ch = camel.charAt(i);
            if (Character.isUpperCase(ch)) {
                sb.append('_').append(Character.toLowerCase(ch));
            } else {
                sb.append(ch);
            }
        }
        return sb.toString();
    }

    /** 一张表:名字到值的表;空表读进来是空列表,也算。不是表是 null。 */
    static Map<String, Object> table(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> out = new LinkedHashMap<>();
            map.forEach((k, v) -> out.put(String.valueOf(k), v));
            return out;
        }
        if (value instanceof List<?> list && list.isEmpty()) {
            return new LinkedHashMap<>();
        }
        return null;
    }

    // ---- 几种现造的 ----

    /** 一串同一种的值。 */
    private record ListCodec<T>(Codec<T> item) implements Codec<List<T>> {

        @Override
        public ScriptType type() {
            return ScriptType.listOf(item.type());
        }

        @Override
        public List<T> decode(Object value) {
            if (!(value instanceof List<?> list)) {
                throw new BadValue("expected a list " + ScriptEngine.IN_USE.typeText(type()) + "; got "
                        + BadValue.given(value));
            }
            List<T> out = new ArrayList<>(list.size());
            for (int i = 0; i < list.size(); i++) {
                try {
                    out.add(item.decode(list.get(i)));
                } catch (BadValue bad) {
                    throw bad.in("item " + (i + 1));
                }
            }
            return List.copyOf(out);
        }

        @Override
        public Object encode(List<T> value) {
            List<Object> out = new ArrayList<>(value.size());
            value.forEach(v -> out.add(item.encode(v)));
            return out;
        }
    }

    /** 名字到同一种值的表。 */
    private record MapCodec<T>(Codec<T> value) implements Codec<Map<String, T>> {

        @Override
        public ScriptType type() {
            return ScriptType.mapOf(value.type());
        }

        @Override
        public Map<String, T> decode(Object given) {
            Map<String, Object> table = table(given);
            if (table == null) {
                throw new BadValue("expected a table of names to values; got " + BadValue.given(given));
            }
            Map<String, T> out = new LinkedHashMap<>();
            table.forEach((k, v) -> {
                try {
                    out.put(k, value.decode(v));
                } catch (BadValue bad) {
                    throw bad.in("field '" + k + "'");
                }
            });
            return out;
        }

        @Override
        public Object encode(Map<String, T> map) {
            Map<String, Object> out = new LinkedHashMap<>();
            map.forEach((k, v) -> out.put(k, value.encode(v)));
            return out;
        }
    }

    /**
     * 几种之一:一个 sealed 接口,它允许的每一种(record)各有自己的值转换;写回去按值的运行期类型,读进来依次试,第一种读得成的就是它。
     * 签名里写成几种之一({@code Entity|Item})。
     */
    private static final class SealedCodec implements Codec<Object> {

        private final List<Codec<Object>> options = new ArrayList<>();
        private final Map<Class<?>, Codec<Object>> byClass = new LinkedHashMap<>();

        @SuppressWarnings("unchecked")
        SealedCodec(Class<?> sealed, String namespace) {
            for (Class<?> permitted : sealed.getPermittedSubclasses()) {
                Codec<Object> codec = (Codec<Object>) of(permitted, namespace);
                options.add(codec);
                byClass.put(permitted, codec);
            }
        }

        @Override
        public ScriptType type() {
            return new ScriptType.Union(options.stream().map(Codec::type).toList());
        }

        @Override
        public Object decode(Object value) {
            BadValue last = null;
            for (Codec<Object> codec : options) {
                try {
                    return codec.decode(value);
                } catch (BadValue bad) {
                    last = bad;
                }
            }
            throw last;
        }

        @Override
        public Object encode(Object value) {
            return byClass.get(value.getClass()).encode(value);
        }
    }

    /** 几个固定值之一:枚举的名字,小写。 */
    private static final class EnumCodec<E extends Enum<E>> implements Codec<E> {

        private final Class<E> type;
        private final List<String> names = new ArrayList<>();

        EnumCodec(Class<E> type) {
            this.type = type;
            for (E e : type.getEnumConstants()) {
                names.add(e.name().toLowerCase(Locale.ROOT));
            }
        }

        @Override
        public ScriptType type() {
            return ScriptType.choice(names);
        }

        @Override
        public E decode(Object value) {
            int at = value instanceof String s ? names.indexOf(s) : -1;
            if (at < 0) {
                throw new BadValue("expected one of " + String.join(", ", names) + "; got " + BadValue.given(value));
            }
            return type.getEnumConstants()[at];
        }

        @Override
        public Object encode(E value) {
            return names.get(value.ordinal());
        }
    }
}
