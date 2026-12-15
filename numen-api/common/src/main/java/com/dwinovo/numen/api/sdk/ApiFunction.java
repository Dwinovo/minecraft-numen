package com.dwinovo.numen.api.sdk;

import com.dwinovo.numen.script.ApiError;
import com.dwinovo.numen.script.ScriptCatalog;
import com.dwinovo.numen.script.ScriptType;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 一个 API 函数的描述,之后不变。登记处({@link ApiRegistry})、派发({@link Dispatcher})、值转换、帮助({@link ApiDocs})、体检
 * ({@link ApiTester})都只读它:名字、在哪执行、怎么交回、参数(名字、位置还是选项、值转换、说明)、返回类型、例子、注意、相关,
 * 以及执行它的{@link Handler}。
 *
 * <p>描述有两个生产者,出来的东西一样:{@link Binder} 从 {@code @Fn} 方法与它的参数 record 反射读出来(Java 插件),{@link #builder}
 * 用代码一项项写出来(脚本里没有 Java 类可读)。生产出来的描述还没有主人({@link #in} 之前没有名字空间与库);登记处给它盖上。
 *
 * <p>参数怎么写:按顺序的对象依次给位置参数({@link Role#REQUIRED},最后可以有一个可以不写的 {@link Role#OPTIONAL} 或收下余下全部的
 * {@link Role#REST}:{@code f(a, b)}、{@code f({a, b})} 一样,一项是一串时展开成它的每一项),写在最后的选项表按名字给选项
 * ({@link Role#OPTION})。
 */
public final class ApiFunction {

    /** 在哪执行。 */
    public enum Side {
        /** 服务端:身体与世界。 */
        SERVER,
        /** 主人客户端:只有那里才有的数据。 */
        CLIENT
    }

    /** 一个参数怎么写。 */
    public enum Role {
        /** 按顺序的对象,必须写。 */
        REQUIRED,
        /** 最后一个按顺序的对象,可以不写。 */
        OPTIONAL,
        /** 最后一个按顺序的对象,收下余下的全部(或只给一张列表)。 */
        REST,
        /** 选项表里的一项,可以不写。 */
        OPTION
    }

    /**
     * 一个参数。
     *
     * @param name    脚本里的名字(下划线)
     * @param codec   它的值转换:{@link Role#REST} 是一项的,可以不写的是里面那个值的
     * @param doc     一句说明;没写是 null
     * @param omitted 不写时会怎样;没写是 null
     */
    public record Param(String name, Role role, Codec<Object> codec, String doc, String omitted) {

        /** 它的类型写在签名里:收下余下全部的写成 {@code T|T[]}。 */
        public ScriptType type() {
            return role == Role.REST ? ScriptType.union(codec.type(), ScriptType.listOf(codec.type())) : codec.type();
        }

        /** 帮助里它的那句话:说明接上不写时会怎样。 */
        public String explained() {
            String said = doc == null ? "" : doc;
            if (omitted != null) {
                said = (said.isEmpty() ? "" : said + " ") + "Omit to " + omitted + ".";
            }
            return said.isEmpty() ? null : said;
        }
    }

    /** 参数读不成:哪一个、错在哪,看得出想写什么时照这一种写法该写成的值。 */
    public static final class BadArgument extends RuntimeException {

        private final transient Param param;
        private final transient Object instead;

        BadArgument(Param param, String message, Object instead) {
            super(message, null, false, false);
            this.param = param;
            this.instead = instead;
        }

        /** 读不成的那一个;说不上是哪一个(多给了对象、写错了选项名)是 null。 */
        public Param param() {
            return param;
        }

        /** 照这一种写法该写成的那个值;看不出是 null。 */
        public Object instead() {
            return instead;
        }
    }

    /**
     * 执行一个函数的那一段:{@code call} 是这一侧的调用({@link ServerCall} 或 {@link ClientCall}),{@code args} 是读好的参数。
     * 交回什么按函数的{@link #kind 种类}:当场的值、{@link Pending}、{@link Job}。反射的生产者把参数组成 record 调那个静态方法;
     * 代码的生产者直接写。
     */
    @FunctionalInterface
    public interface Handler {

        Object invoke(Object call, FnArgs args);

        /**
         * 读好的参数在此刻成不成立(参数 record 的紧凑构造器那类检查):不成立抛 {@link IllegalArgumentException},和读不成同一种
         * {@code bad_argument},在调用处就报,不等派出去。
         */
        default void check(FnArgs args) {}
    }

    private final String namespace;
    private final String library;
    private final String name;
    private final String summary;
    private final Side side;
    private final ScriptCatalog.Kind kind;
    private final List<Param> params;
    private final Codec<Object> returns;
    private final List<String> examples;
    private final List<String> notes;
    private final List<String> seeAlso;
    private final Handler handler;

    /**
     * @throws IllegalArgumentException 描述自相矛盾:名字写不出来、可以不写的位置参数不在位置参数的最后、客户端的函数不当场返回
     */
    ApiFunction(String namespace, String library, String name, String summary, Side side, ScriptCatalog.Kind kind,
                List<Param> params, Codec<Object> returns, List<String> examples, List<String> notes,
                List<String> seeAlso, Handler handler) {
        String bad = Binder.badName(name);
        if (bad != null) {
            throw new IllegalArgumentException(name + ": " + bad);
        }
        boolean lastPositional = false;
        for (Param p : params) {
            bad = Binder.badName(p.name());
            if (bad != null) {
                throw new IllegalArgumentException(name + ": argument " + bad);
            }
            if (p.role() != Role.OPTION && lastPositional) {
                throw new IllegalArgumentException(name + ": " + p.name() + " comes after the argument that may be left "
                        + "out or takes the rest; that one is the last object");
            }
            lastPositional |= p.role() == Role.OPTIONAL || p.role() == Role.REST;
        }
        if (side == Side.CLIENT && kind != ScriptCatalog.Kind.VALUE) {
            throw new IllegalArgumentException(name + ": a function on the owner's client answers at once; Pending "
                    + "and Job are for the server");
        }
        this.namespace = namespace;
        this.library = library;
        this.name = name;
        this.summary = summary;
        this.side = side;
        this.kind = kind;
        this.params = List.copyOf(params);
        this.returns = returns;
        this.examples = List.copyOf(examples);
        this.notes = List.copyOf(notes);
        this.seeAlso = List.copyOf(seeAlso);
        this.handler = handler;
    }

    /** 盖上主人:同一份描述登记进这个名字空间,{@code library} 是 null 就挂在名字空间的表上,否则挂在那个库的表上。 */
    ApiFunction in(String namespace, String library) {
        return new ApiFunction(namespace, library, name, summary, side, kind, params, returns, examples, notes, seeAlso,
                handler);
    }

    /** 用代码写一份描述。 */
    public static FunctionBuilder builder(String name) {
        return new FunctionBuilder(name);
    }

    /** 名字空间;还没登记过(没有主人)是 null。 */
    public String namespace() {
        return namespace;
    }

    /** 库名,不带名字空间:{@code shape};挂在名字空间上的函数,或还没登记过,是 null。 */
    public String library() {
        return library;
    }

    /** 函数名:{@code dig}。 */
    public String name() {
        return name;
    }

    /** 它挂在哪张表下的路径:名字空间({@code plugin}),或名字空间加库名({@code plugin.shape})。 */
    public String table() {
        if (namespace == null) {
            throw new IllegalStateException(name + " is not registered yet");
        }
        return library == null ? namespace : namespace + "." + library;
    }

    /** 脚本里的全名:{@code plugin.dig}、{@code plugin.shape.cyl}。 */
    public String fullName() {
        return table() + "." + name;
    }

    public String summary() {
        return summary;
    }

    public Side side() {
        return side;
    }

    public ScriptCatalog.Kind kind() {
        return kind;
    }

    public List<Param> params() {
        return params;
    }

    /** 返回值的转换({@code void} 的是不返回值的那一个)。 */
    public Codec<Object> returns() {
        return returns;
    }

    public List<String> examples() {
        return examples;
    }

    public List<String> notes() {
        return notes;
    }

    /** 相关函数的全名。 */
    public List<String> seeAlso() {
        return seeAlso;
    }

    /** 选项名。 */
    public Set<String> options() {
        return params.stream().filter(p -> p.role() == Role.OPTION).map(Param::name)
                .collect(Collectors.toCollection(java.util.LinkedHashSet::new));
    }

    /** 按顺序的参数。 */
    public List<Param> positionals() {
        return params.stream().filter(p -> p.role() != Role.OPTION).toList();
    }

    /** 脚本那一侧要知道的:按顺序的对象最多几个、选项名、怎么交回、返回类型与它的样子。 */
    public ScriptCatalog.Function script() {
        List<Param> positionals = positionals();
        boolean rest = !positionals.isEmpty() && positionals.get(positionals.size() - 1).role() == Role.REST;
        return new ScriptCatalog.Function(rest ? Integer.MAX_VALUE : positionals.size(), options(), kind,
                returns.type(), ScriptType.sample(returns.type(), LuaCodecs::classNamed));
    }

    /**
     * 脚本里写的对象与选项按参数名排好(脚本的值原样):按顺序的对象依次给位置参数,收下余下全部的那一个收下余下的(只给了一张列表就是
     * 它;一张只有数的列表是写错了的一格,算一项);选项按名字。
     *
     * @throws BadArgument 对象多了、选项名不对、把位置参数写进了选项表
     */
    public Map<String, Object> named(List<Object> objects, Map<String, Object> options) {
        List<Param> positionals = positionals();
        Map<String, Object> out = new LinkedHashMap<>();
        for (int i = 0; i < positionals.size() && i < objects.size(); i++) {
            Param p = positionals.get(i);
            if (p.role() == Role.REST) {
                List<Object> rest = objects.subList(i, objects.size());
                out.put(p.name(), rest.size() == 1 && rest.get(0) instanceof List<?> list
                        && Positions.coordinates(list) == null ? list : new ArrayList<>(rest));
                break;
            }
            out.put(p.name(), objects.get(i));
        }
        boolean rest = !positionals.isEmpty() && positionals.get(positionals.size() - 1).role() == Role.REST;
        if (!rest && objects.size() > positionals.size()) {
            throw new BadArgument(null, "takes " + (positionals.isEmpty() ? "no objects"
                    : positionals.size() + " object(s)") + ", got " + objects.size()
                    + "; a position is one table {x = …, y = …, z = …}", null);
        }
        for (Map.Entry<String, Object> option : options.entrySet()) {
            Param p = params.stream().filter(q -> q.name().equals(option.getKey())).findFirst().orElse(null);
            if (p == null) {
                throw new BadArgument(null, "unknown option '" + option.getKey() + "'; the options are: "
                        + (options().isEmpty() ? "none" : String.join(", ", options())), null);
            }
            if (p.role() != Role.OPTION) {
                throw new BadArgument(p, "'" + p.name() + "' is an object, not an option: give it in order before "
                        + "the options table", null);
            }
            out.put(p.name(), option.getValue());
        }
        return out;
    }

    /**
     * 按参数名排好的脚本的值读成参数。nil 与没写同义:没写的可以不写的参数不在里面。
     *
     * @throws BadArgument 缺了必须写的、一个值读不成(说哪一个参数、要什么、给了什么)、读好的参数此刻不成立
     */
    public FnArgs decode(Map<String, Object> named) {
        if (params.isEmpty() && !named.isEmpty()) {
            throw new BadArgument(null, "takes no arguments, got " + String.join(", ", named.keySet()), null);
        }
        Map<String, Object> values = new LinkedHashMap<>();
        for (Param p : params) {
            Object given = named.get(p.name());
            if (given == null) {
                if (p.role() == Role.REQUIRED || p.role() == Role.REST) {
                    throw new BadArgument(p, "argument '" + p.name() + "' is missing (or nil)", null);
                }
                continue;
            }
            try {
                if (p.role() == Role.REST) {
                    List<Object> items = Positions.items(given);
                    List<Object> out = new ArrayList<>(items.size());
                    for (int k = 0; k < items.size(); k++) {
                        try {
                            out.add(p.codec().decode(items.get(k)));
                        } catch (BadValue bad) {
                            throw items.size() == 1 ? bad : bad.in("item " + (k + 1));
                        }
                    }
                    values.put(p.name(), List.copyOf(out));
                } else {
                    values.put(p.name(), p.codec().decode(given));
                }
            } catch (BadValue bad) {
                throw new BadArgument(p, "argument '" + p.name() + "': " + bad.getMessage(), bad.instead());
            }
        }
        FnArgs args = new FnArgs(values);
        try {
            handler.check(args);
        } catch (IllegalArgumentException wrong) {
            throw new BadArgument(null, wrong.getMessage(), null);
        }
        return args;
    }

    /** 读好的参数写回脚本的值,按参数名(没写的可以不写的参数不在里面);{@link #decode} 读回来是同一份。 */
    public Map<String, Object> encode(FnArgs values) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (Param p : params) {
            Object v = values.values().get(p.name());
            if (v == null) {
                continue;
            }
            if (p.role() == Role.REST) {
                List<Object> items = new ArrayList<>();
                ((List<?>) v).forEach(item -> items.add(p.codec().encode(item)));
                out.put(p.name(), items);
            } else {
                out.put(p.name(), p.codec().encode(v));
            }
        }
        return out;
    }

    /**
     * 执行它:{@code call} 是这一侧的调用({@link ServerCall} 或 {@link ClientCall}),{@code values} 是读好的参数。
     *
     * @throws ApiError 它说的失败
     */
    Object invoke(Object call, FnArgs values) {
        return handler.invoke(call, values);
    }

    @Override
    public String toString() {
        return fullName();
    }
}
