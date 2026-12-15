package com.dwinovo.numen.script;

import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;

/**
 * 脚本里能调的:API 登记处的每个函数一个宿主函数,挂在一张表下(第 ① 层):名字空间的函数在名字空间那张表上({@code minecraft.walk}),库的函数
 * 在库那张表上({@code minecraft.shape.cyl})。再加上模块(用脚本语言写的函数表,按名字直接用:{@code my.lumber.chop(…)};和宿主表同名的模块
 * 给那张表加函数)。目录由登记处现算交来(Numen API 的 {@code ApiRegistry}),这里不另记一份函数表。
 *
 * @param tables  表的路径({@code minecraft}、{@code minecraft.shape})→ 函数名 → 这个函数在脚本这一侧要知道的
 * @param modules 模块从哪来:用到时才问,所以每次运行读到的是此刻的正文
 * @param classes 声明了的类,按名字:返回值里哪些是带方法的值({@link ScriptType.Class#home})由它们说
 */
public record ScriptCatalog(Map<String, Map<String, Function>> tables, ModuleSource modules,
                            Map<String, ScriptType.Class> classes) {

    /** 一次调用怎么交回:当场的值、等了一会儿的值、占身体的活收尾才交回的值。登记时由函数的返回类型定。 */
    public enum Kind {
        /** 当场返回。 */
        VALUE,
        /** 等主人答复或下一刻才返回;不占任务槽。 */
        PENDING,
        /** 占身体、进任务槽:受理回执带活的编号,程序等它的 task_finished。 */
        JOB
    }

    /** 模块从哪来。两个方法都可能在脚本的线程上被调。 */
    public interface ModuleSource {

        /** 叫这个名字({@code minecraft}、{@code minecraft.shape}、{@code my.lumber})的模块此刻的正文;没有是 null。 */
        String code(String name);

        /** 有哪些模块,按名字排。 */
        java.util.List<String> names();

        /** 一个模块都没有。 */
        ModuleSource NONE = new ModuleSource() {
            @Override
            public String code(String name) {
                return null;
            }

            @Override
            public java.util.List<String> names() {
                return java.util.List.of();
            }
        };
    }

    /**
     * 一个函数在脚本这一侧要知道的。
     *
     * @param positions 按顺序的对象最多几个;最后一个收余下全部的是 {@link Integer#MAX_VALUE}
     * @param options   选项表里能写的名字:写在最后的一张表,键全是这些名字时才是选项表,否则它是一个对象(一个 Pos、一只实体)
     * @param kind      它怎么交回
     * @param returns   它返回的值的类型
     * @param sample    它返回值的样子(按返回类型现造,数都是 0、列表里一项):只读不跑一段正文时,调用返回它,取字段的写法照样读得通
     */
    public record Function(int positions, java.util.Set<String> options, Kind kind, ScriptType returns,
                           Object sample) {

        public Function {
            options = java.util.Set.copyOf(options);
        }

        /**
         * 写在最后的这张名字表是不是选项表:空表是;键全是选项名是;按顺序的对象已经给满了(再没有能收它的位置)也是——写错了选项名
         * 的,读参数那一处会说是哪个。别的(一个 Pos、一个方块、一只实体)是一个对象。
         */
        public boolean optionsTable(java.util.Map<?, ?> table, int objectsBefore) {
            return table.isEmpty() || objectsBefore >= positions
                    || table.keySet().stream().allMatch(k -> options.contains(String.valueOf(k)));
        }
    }

    public ScriptCatalog {
        TreeMap<String, Map<String, Function>> copy = new TreeMap<>();
        tables.forEach((path, functions) -> copy.put(path, Collections.unmodifiableMap(new TreeMap<>(functions))));
        tables = Collections.unmodifiableMap(copy);
        classes = Map.copyOf(classes);
    }

    /**
     * 一个返回值按它的类型标出带方法的值:类型里遇到方法写在模块里的类({@link ScriptType.Class#home}),那一处的值包成
     * {@code wrap.apply(类, 值)};列表与表照类型往里走。
     */
    public Object mark(Object value, ScriptType type, java.util.function.BiFunction<ScriptType.Class, Object, Object> wrap) {
        if (value == null || type == null) {
            return value;
        }
        if (type instanceof ScriptType.Named n) {
            ScriptType.Class c = classes.get(n.name());
            if (c == null) {
                return value;
            }
            Object inner = value;
            if (c.items() != null && value instanceof java.util.List<?> list) {
                inner = list.stream().map(v -> mark(v, c.items(), wrap)).toList();
            } else if (value instanceof Map<?, ?> map) {
                inner = fields(map, c, wrap);
            }
            return c.home() == null ? inner : wrap.apply(c, inner);
        } else if (type instanceof ScriptType.ListOf l) {
            return value instanceof java.util.List<?> list
                    ? list.stream().map(v -> mark(v, l.item(), wrap)).toList() : value;
        } else if (type instanceof ScriptType.MapOf m) {
            return value instanceof Map<?, ?> map ? values(map, m.value(), wrap) : value;
        } else if (type instanceof ScriptType.Table t) {
            return value instanceof Map<?, ?> map ? fields(map, t.fields(), wrap) : value;
        } else if (type instanceof ScriptType.Union u) {
            for (ScriptType option : u.options()) {
                if (fits(value, option)) {
                    return mark(value, option, wrap);
                }
            }
            return value;
        } else if (type instanceof ScriptType.Simple s) {
            return value;
        } else {
            ScriptType.Choice c = (ScriptType.Choice) type;
            return value;
        }
    }

    /** 一个类的字段(连同继承来的)按各自的类型标。 */
    private Map<String, Object> fields(Map<?, ?> map, ScriptType.Class c,
                                       java.util.function.BiFunction<ScriptType.Class, Object, Object> wrap) {
        java.util.List<ScriptType.Field> all = new java.util.ArrayList<>(c.fields());
        for (ScriptType.Class up = c.parent() == null ? null : classes.get(c.parent()); up != null;
             up = up.parent() == null ? null : classes.get(up.parent())) {
            all.addAll(up.fields());
        }
        return fields(map, all, wrap);
    }

    private Map<String, Object> fields(Map<?, ?> map, java.util.List<ScriptType.Field> fields,
                                       java.util.function.BiFunction<ScriptType.Class, Object, Object> wrap) {
        Map<String, Object> out = new java.util.LinkedHashMap<>();
        map.forEach((k, v) -> {
            ScriptType field = fields.stream().filter(f -> f.name().equals(String.valueOf(k))).map(ScriptType.Field::type)
                    .findFirst().orElse(null);
            out.put(String.valueOf(k), mark(v, field, wrap));
        });
        // 收起来的字段同样按类型标,仍旧收着
        return map instanceof JsonValues.Folded f ? new JsonValues.Folded(out, fields(f.folded(), fields, wrap)) : out;
    }

    private Map<String, Object> values(Map<?, ?> map, ScriptType value,
                                       java.util.function.BiFunction<ScriptType.Class, Object, Object> wrap) {
        Map<String, Object> out = new java.util.LinkedHashMap<>();
        map.forEach((k, v) -> out.put(String.valueOf(k), mark(v, value, wrap)));
        return out;
    }

    /** 几种之一里这一种对不对得上这个值:基本值的种类对得上({@link ScriptType#kinds}),类的必有字段都在。说不出种类的都对得上。 */
    private boolean fits(Object value, ScriptType type) {
        if (type instanceof ScriptType.Union u) {
            return u.options().stream().anyMatch(o -> fits(value, o));
        }
        java.util.Optional<java.util.Set<ScriptType.Kind>> kinds = ScriptType.kinds(type, classes::get);
        if (kinds.isPresent() && !kinds.get().contains(kindOf(value))) {
            return false;
        }
        if (type instanceof ScriptType.Named n && value instanceof Map<?, ?> map) {
            ScriptType.Class c = classes.get(n.name());
            return c == null || c.fields().stream().allMatch(f -> f.optional() || map.containsKey(f.name()));
        }
        return true;
    }

    /** 一个值是哪种基本值;不是脚本里会有的值是 null。 */
    private static ScriptType.Kind kindOf(Object value) {
        if (value == null) {
            return ScriptType.Kind.NIL;
        } else if (value instanceof Boolean) {
            return ScriptType.Kind.BOOLEAN;
        } else if (value instanceof Number) {
            return ScriptType.Kind.NUMBER;
        } else if (value instanceof String) {
            return ScriptType.Kind.STRING;
        } else if (value instanceof java.util.List<?>) {
            return ScriptType.Kind.LIST;
        } else if (value instanceof Map<?, ?>) {
            return ScriptType.Kind.TABLE;
        } else {
            return null;
        }
    }

    /** 这个函数;没有是 null。 */
    public Function function(String table, String name) {
        Map<String, Function> functions = tables.get(table);
        return functions == null ? null : functions.get(name);
    }
}
