package com.dwinovo.numen.api.sdk;

import com.dwinovo.numen.script.FunctionDoc;
import com.dwinovo.numen.script.ScriptEngine;
import com.dwinovo.numen.script.ScriptType;
import com.dwinovo.numen.api.script.Modules;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * API 的说明,全由登记({@link ApiFunction})与模块里函数上面的注释生成,没有手写的第二份。以类型签名呈现(Lua 是 LuaLS 的注解,由脚本
 * 引擎写)。各部件的用处:
 *
 * <ul>
 *   <li>一个名字空间、一个库、一个函数、一个模块函数的文字({@link #namespace}、{@link #library}、{@link #function}、{@link #written}):
 *       {@link ApiSearch} 按名字或关键字把它们交给模型;</li>
 *   <li>写错时附上的用法({@link #usage});</li>
 *   <li>整份 LuaLS 存根({@link #stubs})与机器可读的元数据({@link #metadata}):编辑器、评测与工具读。</li>
 * </ul>
 *
 * <p>一个名字空间的表上是它的函数与它的库({@code plugin.dig}、{@code plugin.shape});库的表上是库的函数({@code plugin.shape.cyl})。
 * 用脚本语言写的模块({@link Modules})在同名的表上加函数:模块 {@code plugin} 的函数加进名字空间那张表,模块 {@code plugin.shape} 的加进库。
 */
public final class ApiDocs {

    private ApiDocs() {}

    /** 一个库(宿主登记的,或只有一个 Lua 模块的)的一行:{@code plugin.shape — 说明 cyl, sphere}。 */
    private record LibraryLine(String name, String summary, List<String> functions) {}

    /** 这个名字空间下的库,宿主登记的与只有一个 Lua 模块的,按名字:每个一行的材料。 */
    private static List<LibraryLine> libraries(String namespace, Map<String, Written> written, Modules modules) {
        Map<String, LibraryLine> out = new java.util.TreeMap<>();
        for (ApiRegistry.Library library : ApiRegistry.librariesIn(namespace)) {
            List<String> names = new ArrayList<>();
            library.functions().forEach(f -> names.add(f.name()));
            names.addAll(writtenIn(library.fullName(), written));
            out.put(library.fullName(), new LibraryLine(library.fullName(), library.summary(), names));
        }
        modules.all().forEach((name, module) -> {
            if (name.startsWith(namespace + ".") && !out.containsKey(name)) {
                out.put(name, new LibraryLine(name, module.summary() == null ? "" : module.summary(),
                        writtenIn(name, written)));
            }
        });
        return List.copyOf(out.values());
    }

    // ---- 一个名字空间、一个库、一个函数、一个模块函数 ----

    /**
     * 一个名字空间的那张表:每个函数一行签名(模块里定义在这张表里的接在后面),再是它的库每个一行(说明与函数名)。库的函数在
     * {@link #library},引用到的类在各个函数的帮助里。
     */
    static String namespaceTable(String namespace, Map<String, Written> written, Modules modules) {
        return ScriptEngine.IN_USE.tableText(namespace, "", namespaceLines(namespace, written, modules));
    }

    private static List<String> namespaceLines(String namespace, Map<String, Written> written, Modules modules) {
        ScriptEngine engine = ScriptEngine.IN_USE;
        List<String> lines = new ArrayList<>();
        ApiRegistry.functionsIn(namespace).forEach(fn -> lines.add(engine.functionLine(doc(fn))));
        written.forEach((name, fn) -> {
            if (fn.module().equals(namespace)) {
                lines.add(engine.definedLine(fn.defined()));
            }
        });
        for (LibraryLine library : libraries(namespace, written, modules)) {
            lines.add(engine.tableLine(library.name().substring(namespace.length() + 1), library.name(),
                    (library.summary() + " " + String.join(", ", library.functions())).strip()));
        }
        return lines;
    }

    /** 一个名字空间:它登记的说明(没有登记就没有),接着它的那张表(表里什么也没有时只有说明)。 */
    static String namespace(String namespace, Map<String, Written> written, Modules modules) {
        String guide = ApiRegistry.guide(namespace);
        List<String> lines = namespaceLines(namespace, written, modules);
        if (guide != null && lines.isEmpty()) {
            return guide;
        }
        String table = ScriptEngine.IN_USE.tableText(namespace, "", lines);
        return guide == null ? table : guide + "\n\n" + table;
    }

    /**
     * 一个库:说明,每个函数一行签名(模块里定义在这个库的表里的接在后面),再是这些签名引用到的类({@code sharedClasses} 为假时共用的几种
     * 不写)。库是宿主登记的,或只有一个 Lua 模块。
     */
    static String library(String name, Map<String, Written> written, Modules modules, boolean sharedClasses) {
        ScriptEngine engine = ScriptEngine.IN_USE;
        ApiRegistry.Library host = ApiRegistry.library(name);
        List<String> lines = new ArrayList<>();
        Set<String> named = new LinkedHashSet<>();
        if (host != null) {
            for (ApiFunction fn : host.functions()) {
                FunctionDoc doc = doc(fn);
                lines.add(engine.functionLine(doc));
                named.addAll(named(doc));
            }
        }
        written.forEach((fnName, fn) -> {
            if (fn.module().equals(name)) {
                lines.add(engine.definedLine(fn.defined()));
            }
        });
        Modules.Module module = modules.get(name);
        String summary = host != null ? host.summary() : module == null || module.summary() == null ? "" : module.summary();
        return engine.tableText(name, summary, lines) + classes(named, modules, sharedClasses);
    }

    /** 一个函数,给全:签名(逐个参数带说明、返回什么)、选项与结果的字段、例子、注意、相关,再是它引用到的类。 */
    static String function(ApiFunction fn, Modules modules) {
        FunctionDoc doc = doc(fn);
        return ScriptEngine.IN_USE.functionText(doc) + classes(named(doc), modules, true);
    }

    /** 模块函数的帮助:它上面的注释(带类型注解)与定义行,它在哪个模块里。 */
    static String written(Written fn) {
        ScriptEngine engine = ScriptEngine.IN_USE;
        return engine.definedText(fn.defined()) + "\n" + engine.comment("Written in " + engine.language()
                + " in the module " + fn.module() + ".");
    }

    /**
     * 写错时 {@code usage:} 那一段:怎么调,接着缩进列出例子——例子就是正确的写法,照着改比读语法可靠。
     * {@code plugin.dig(blocks..., {count=…})}。
     */
    public static String usage(ApiFunction fn) {
        List<String> parts = new ArrayList<>();
        List<String> options = new ArrayList<>();
        for (ApiFunction.Param p : fn.params()) {
            switch (p.role()) {
                case REQUIRED -> parts.add(p.name());
                case OPTIONAL -> parts.add("[" + p.name() + "]");
                case REST -> parts.add(p.name() + "...");
                case OPTION -> options.add(p.name() + "=" + (p.codec().type() == ScriptType.BOOLEAN ? "true" : "…"));
            }
        }
        if (!options.isEmpty()) {
            parts.add("{" + String.join(", ", options) + "}");
        }
        StringBuilder sb = new StringBuilder(fn.fullName()).append('(').append(String.join(", ", parts)).append(')');
        for (String example : fn.examples()) {
            sb.append("\n  e.g. ").append(example);
        }
        return sb.toString();
    }

    /** 一个函数的说明,交给脚本引擎写成签名:按顺序的对象各一个参数,选项合成最后一个选项表,字段带说明。 */
    static FunctionDoc doc(ApiFunction fn) {
        List<FunctionDoc.Param> out = new ArrayList<>();
        List<ScriptType.Field> options = new ArrayList<>();
        for (ApiFunction.Param p : fn.params()) {
            switch (p.role()) {
                case OPTION -> options.add(ScriptType.optional(p.name(), p.codec().type(), p.explained()));
                case REST -> out.add(new FunctionDoc.Param(p.name(), p.codec().type(), true, false, p.explained()));
                default -> out.add(new FunctionDoc.Param(p.name(), p.codec().type(), false,
                        p.role() == ApiFunction.Role.OPTIONAL, p.explained()));
            }
        }
        if (!options.isEmpty()) {
            out.add(new FunctionDoc.Param("opts", new ScriptType.Table(options), false, true, null));
        }
        return new FunctionDoc(fn.fullName(), fn.summary(), out, fn.returns().type(), fn.examples(), fn.notes(),
                fn.seeAlso());
    }

    // ---- 类 ----

    /** 引用到的类的声明,接在后面;{@code sharedClasses} 为假时共用的几种不写(存根里它们在最前,不重复)。没有是空串。 */
    private static String classes(Set<String> named, Modules modules, boolean sharedClasses) {
        StringBuilder sb = new StringBuilder();
        Set<String> shared = sharedClasses ? Set.of() : sharedWithTheirs();
        for (String name : named) {
            ScriptType.Class c = LuaCodecs.classNamed(name);
            if (c != null && !shared.contains(name)) {
                sb.append("\n\n").append(classText(c, modules));
            }
        }
        return sb.toString();
    }

    /** 共用的几种类与它们的字段里引用到的类:存根在最前写一次,每张表不再重复。 */
    private static Set<String> sharedWithTheirs() {
        Set<String> out = new LinkedHashSet<>();
        for (String shared : LuaCodecs.SHARED) {
            collect(new ScriptType.Named(shared), out);
        }
        return out;
    }

    /** 一个类的声明,带上写在它的模块里的方法(那个模块此刻在的话)。 */
    static String classText(ScriptType.Class c, Modules modules) {
        ScriptEngine engine = ScriptEngine.IN_USE;
        Modules.Module home = c.home() == null ? null : modules.get(c.home());
        String simple = c.name().substring(c.name().lastIndexOf('.') + 1);
        return engine.classText(c, home == null ? List.of() : engine.methods(simple, home.code()));
    }

    /** 一个函数的参数与返回类型里按名字引用的类,连同这些类的字段里再引用的,按出现的先后。 */
    static Set<String> named(FunctionDoc fn) {
        Set<String> out = new LinkedHashSet<>();
        fn.params().forEach(p -> collect(p.type(), out));
        collect(fn.returns(), out);
        return out;
    }

    private static void collect(ScriptType type, Set<String> out) {
        if (type instanceof ScriptType.Named n) {
            if (out.add(n.name())) {
                ScriptType.Class c = LuaCodecs.classNamed(n.name());
                if (c != null) {
                    if (c.parent() != null) {
                        collect(new ScriptType.Named(c.parent()), out);
                    }
                    c.fields().forEach(f -> collect(f.type(), out));
                    if (c.items() != null) {
                        collect(c.items(), out);
                    }
                }
            }
        } else if (type instanceof ScriptType.ListOf l) {
            collect(l.item(), out);
        } else if (type instanceof ScriptType.MapOf m) {
            collect(m.value(), out);
        } else if (type instanceof ScriptType.Union u) {
            u.options().forEach(o -> collect(o, out));
        } else if (type instanceof ScriptType.Table t) {
            t.fields().forEach(f -> collect(f.type(), out));
        } else if (type instanceof ScriptType.Simple) {
        } else if (type instanceof ScriptType.Choice) {
        }
    }

    // ---- 模块函数 ----

    /** 模块里定义的一个函数:定义它的模块,与它的定义。 */
    record Written(String module, ScriptEngine.Defined defined) {}

    /** 模块里定义的函数:{@code 模块.函数}({@code plugin.explore}、{@code plugin.shape.box})→ 它,按模块名、模块里出现的顺序。 */
    static Map<String, Written> written(Modules modules) {
        Map<String, Written> out = new LinkedHashMap<>();
        modules.all().forEach((name, module) -> {
            for (ScriptEngine.Defined fn : ScriptEngine.IN_USE.functions(name, module.code())) {
                out.put(fn.name(), new Written(name, fn));
            }
        });
        return out;
    }

    /** 一个模块里的函数名,按出现的先后。 */
    private static List<String> writtenIn(String module, Map<String, Written> written) {
        List<String> names = new ArrayList<>();
        String prefix = module + ".";
        written.forEach((name, fn) -> {
            if (fn.module().equals(module)) {
                names.add(name.substring(prefix.length()));
            }
        });
        return names;
    }

    // ---- 存根与元数据 ----

    /**
     * 整份 API 的 LuaLS 存根:共用的类,每个名字空间的表(连同它的模块函数)与它的库的表的签名,以及它们引用的类,每个函数的全部说明。
     * 放进编辑器的工作区,写程序时就有补全与类型检查。
     */
    public static String stubs(Modules modules) {
        ScriptEngine engine = ScriptEngine.IN_USE;
        Map<String, Written> written = written(modules);
        StringBuilder sb = new StringBuilder(engine.comment("Numen API — generated from the registry; do not edit."));
        sb.append("\n").append(engine.comment("@meta"));
        for (String shared : sharedWithTheirs()) {
            sb.append("\n\n").append(classText(LuaCodecs.classNamed(shared), modules));
        }
        for (String namespace : namespaces(modules.companion())) {
            sb.append("\n\n").append(namespaceTable(namespace, written, modules));
            for (ApiFunction fn : ApiRegistry.functionsIn(namespace)) {
                sb.append("\n\n").append(engine.functionText(doc(fn)));
            }
            for (LibraryLine library : libraries(namespace, written, modules)) {
                sb.append("\n\n").append(library(library.name(), written, modules, false));
                ApiRegistry.Library host = ApiRegistry.library(library.name());
                for (ApiFunction fn : host == null ? List.<ApiFunction>of() : host.functions()) {
                    sb.append("\n\n").append(engine.functionText(doc(fn)));
                }
            }
        }
        return sb.toString();
    }

    /**
     * 机器可读的元数据(JSON):每个函数的全名、在哪执行、怎么交回、参数(名字、怎么写、类型、说明)、返回类型、例子、注意、相关,
     * 以及声明了的类。给工具读,生成别的视图;Numen 的 lint 报告把它与 {@link #stubs} 一起写出来。
     */
    public static String metadata() {
        JsonArray functions = new JsonArray();
        for (ApiFunction fn : ApiRegistry.functions()) {
            functions.add(functionJson(fn));
        }
        JsonObject out = new JsonObject();
        out.add("functions", functions);
        out.add("classes", classesJson());
        return new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(out);
    }

    /**
     * 这位主人的同伴此刻能用的名字空间:引擎自己的({@link com.dwinovo.numen.api.NumenPlugins#NUMEN})排头一个,其余的是插件,按名字排:有登记了的
     * 函数或库,或登记了说明(没有函数、只给别的插件多一类名词的插件也算),并且主人的客户端提供它(目标模组只在客户端的联动,
     * 主人的客户端没报它就不列、不给帮助,判据在 {@code ClientMods#offered})。系统提示里的那一行就是它们。
     *
     * @param companion 她;不是谁的视图(只读随模组发布的文字)是 null,都列
     */
    public static List<String> namespaces(UUID companion) {
        return java.util.stream.Stream.concat(ApiRegistry.namespaces().stream(), ApiRegistry.guideNamespaces().stream())
                .filter(n -> com.dwinovo.numen.api.plugin.ClientMods.offered(companion, n))
                .distinct().sorted(java.util.Comparator
                        .comparing((String n) -> !n.equals(com.dwinovo.numen.api.NumenPlugins.NUMEN))
                        .thenComparing(java.util.Comparator.naturalOrder())).toList();
    }

    private static JsonObject functionJson(ApiFunction fn) {
        ScriptEngine engine = ScriptEngine.IN_USE;
        JsonObject o = new JsonObject();
        o.addProperty("name", fn.fullName());
        o.addProperty("summary", fn.summary());
        o.addProperty("side", fn.side().name().toLowerCase(java.util.Locale.ROOT));
        o.addProperty("kind", fn.kind().name().toLowerCase(java.util.Locale.ROOT));
        JsonArray params = new JsonArray();
        for (ApiFunction.Param p : fn.params()) {
            JsonObject param = new JsonObject();
            param.addProperty("name", p.name());
            param.addProperty("role", p.role().name().toLowerCase(java.util.Locale.ROOT));
            param.addProperty("type", engine.typeText(p.codec().type()));
            if (p.doc() != null) {
                param.addProperty("doc", p.doc());
            }
            if (p.omitted() != null) {
                param.addProperty("omitted", p.omitted());
            }
            params.add(param);
        }
        o.add("params", params);
        o.addProperty("returns", engine.typeText(fn.returns().type()));
        o.add("examples", new Gson().toJsonTree(fn.examples()));
        o.add("notes", new Gson().toJsonTree(fn.notes()));
        o.add("see_also", new Gson().toJsonTree(fn.seeAlso()));
        return o;
    }

    private static JsonObject classesJson() {
        ScriptEngine engine = ScriptEngine.IN_USE;
        JsonObject classes = new JsonObject();
        LuaCodecs.classes().forEach((name, c) -> classes.addProperty(name, classText(c, Modules.factory())));
        return classes;
    }
}
