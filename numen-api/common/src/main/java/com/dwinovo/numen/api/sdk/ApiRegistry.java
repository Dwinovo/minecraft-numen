package com.dwinovo.numen.api.sdk;

import com.dwinovo.numen.api.agent.scope.Handle;
import com.dwinovo.numen.script.ScriptCatalog;
import com.dwinovo.numen.script.ScriptEngine;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 登记处:名字空间里有哪些函数、哪些库。登记表是进程级的静态表,由各模组的公共初始化代码登记——主人客户端与服务端各跑一遍
 * 同一份登记。Numen 自己(引擎与内容)与插件走同一扇门 {@code NumenPlugins.register(名字空间, n -> n.api(类))}。
 *
 * <p>一个名字空间下就是一层函数 {@code 名字空间.函数},和只算东西、不动身体也不改世界的库 {@code 名字空间.库.函数}(一张表,见
 * {@link Library})。一个名字空间里函数名与库名不重,先登记的归谁;插件拿到的门只往自己的名字空间里登记——碰不到别人的名字由形状保证。
 * 硬错误(名字写不出来、名字已经有主、函数绑定不了,见 {@link Binder})在登记那一刻抛出;风格交给 {@link ApiTester#lint}。
 */
public final class ApiRegistry {

    private ApiRegistry() {}

    /**
     * 一个库:名字空间下的一张表,里面的函数只算东西(设计、读数),不动身体也不改世界。
     *
     * @param functions 按名字排好
     */
    public record Library(String namespace, String name, String summary, List<ApiFunction> functions) {

        /** 库的全名:{@code plugin.shape}。 */
        public String fullName() {
            return namespace + "." + name;
        }

        /** 这个名字的函数;没有是 null。 */
        public ApiFunction function(String fn) {
            return functions.stream().filter(f -> f.name().equals(fn)).findFirst().orElse(null);
        }
    }

    /** 函数的全名 → 函数,按名字排序:帮助与系统提示索引的顺序不随插件的加载先后变,字节稳定。 */
    private static final Map<String, ApiFunction> FUNCTIONS = new TreeMap<>();

    /** 库的全名 → 库,同样按名字排序。 */
    private static final Map<String, Library> LIBRARIES = new TreeMap<>();

    /** 名字空间 → 它的说明(Markdown),按名字排序,和函数一样字节稳定。 */
    private static final Map<String, String> GUIDES = new TreeMap<>();

    /** 引擎自己占的全局名:名字空间不能占。 */
    private static final List<String> ENGINE_GLOBALS = List.of("raise", "require");

    /**
     * 名字空间写不写得出来:小写字母开头、{@code [a-z0-9_]},不撞语言的关键字、自带全局与引擎的全局。
     *
     * @throws IllegalArgumentException 写不出来
     */
    public static void checkNamespace(String namespace) {
        String bad = Binder.badName(namespace);
        if (bad == null && ENGINE_GLOBALS.contains(namespace)) {
            bad = "'" + namespace + "' is a global the engine already uses";
        }
        if (bad == null) {
            bad = ScriptEngine.IN_USE.moduleName(namespace);
        }
        if (bad != null) {
            throw new IllegalArgumentException("namespace " + bad);
        }
    }

    /**
     * 登记名字空间下的函数:{@code functions} 里每个 {@link Fn} 方法是名字空间的一个函数(反射读出函数的描述,见 {@link Binder})。
     *
     * @return 撤回这些函数的句柄:撤掉后这些全名又没有主了
     * @throws IllegalArgumentException 名字写不出来、有一个全名已经有主、有函数绑定不了
     */
    public static Handle register(String namespace, Class<?> functions) {
        return register(namespace, Binder.bind(namespace, null, functions));
    }

    /**
     * 登记名字空间下的函数:{@code functions} 是各个函数的描述(反射读的或代码写的,来路一样)。
     *
     * @return 撤回这些函数的句柄:撤掉后这些全名又没有主了
     * @throws IllegalArgumentException 名字写不出来、没有函数、函数重名、有一个全名已经有主
     */
    public static Handle register(String namespace, List<ApiFunction> functions) {
        return add(namespace, null, "", functions);
    }

    /**
     * 登记名字空间下的一个库:{@code functions} 里每个 {@link Fn} 方法是库那张表的一个函数。
     *
     * @return 撤回这个库的句柄:撤掉后这个全名又没有主了
     * @throws IllegalArgumentException 名字写不出来、库名已经有主、有函数绑定不了
     */
    public static Handle registerLibrary(String namespace, String name, String summary, Class<?> functions) {
        return registerLibrary(namespace, name, summary, Binder.bind(namespace, name, functions));
    }

    /**
     * 登记名字空间下的一个库:{@code functions} 是库里各个函数的描述。
     *
     * @return 撤回这个库的句柄:撤掉后这个全名又没有主了
     * @throws IllegalArgumentException 名字写不出来、库名已经有主、没有函数、函数重名
     */
    public static Handle registerLibrary(String namespace, String name, String summary, List<ApiFunction> functions) {
        return add(namespace, name, summary == null ? "" : summary, functions);
    }

    private static synchronized Handle add(String namespace, String library, String summary,
                                           List<ApiFunction> functions) {
        checkNamespace(namespace);
        String where = library == null ? namespace : namespace + "." + library;
        if (library != null) {
            String bad = Binder.badName(library);
            if (bad != null) {
                throw new IllegalArgumentException("library " + where + ": " + bad);
            }
            claim(where);
        }
        if (functions.isEmpty()) {
            throw new IllegalArgumentException(where + " has no function");
        }
        List<ApiFunction> owned = new ArrayList<>();
        for (ApiFunction fn : functions.stream().sorted(java.util.Comparator.comparing(ApiFunction::name)).toList()) {
            if (!owned.isEmpty() && owned.get(owned.size() - 1).name().equals(fn.name())) {
                throw new IllegalArgumentException(where + " has the function " + fn.name() + " twice");
            }
            ApiFunction mine = fn.in(namespace, library);
            if (library == null) {
                claim(mine.fullName());
            }
            owned.add(mine);
        }
        if (library != null) {
            Library made = new Library(namespace, library, summary, List.copyOf(owned));
            LIBRARIES.put(where, made);
            return Handle.once(() -> {
                synchronized (ApiRegistry.class) {
                    if (LIBRARIES.get(where) == made) {
                        LIBRARIES.remove(where);
                    }
                }
            });
        }
        owned.forEach(fn -> FUNCTIONS.put(fn.fullName(), fn));
        return Handle.once(() -> {
            synchronized (ApiRegistry.class) {
                owned.forEach(fn -> FUNCTIONS.remove(fn.fullName(), fn));
            }
        });
    }

    /** 一个全名(函数或库)此刻有没有主:一个名字空间里函数名与库名是同一张名单。 */
    private static void claim(String fullName) {
        if (FUNCTIONS.containsKey(fullName) || LIBRARIES.containsKey(fullName)) {
            throw new IllegalArgumentException(fullName + " already has an owner: a function or library name is "
                    + "used once in its namespace, and a plugin adds only to its own namespace");
        }
    }

    /**
     * 登记一个名字空间的说明:这个插件是干什么的、几组函数怎么配合、例子(Markdown)。{@code ApiSearch} 查到这个名字空间时把它交给模型。
     * 不强制写;一个名字空间只有一份。
     *
     * @return 撤回它的句柄
     * @throws IllegalArgumentException 名字空间写不出来、这个名字空间已经有一份、说明是空的
     */
    public static synchronized Handle registerGuide(String namespace, String guide) {
        checkNamespace(namespace);
        if (guide == null || guide.isBlank()) {
            throw new IllegalArgumentException("the guide of " + namespace + " is empty");
        }
        if (GUIDES.containsKey(namespace)) {
            throw new IllegalArgumentException("the namespace " + namespace + " already has a guide");
        }
        String made = guide.strip();
        GUIDES.put(namespace, made);
        return Handle.once(() -> {
            synchronized (ApiRegistry.class) {
                if (GUIDES.get(namespace) == made) {
                    GUIDES.remove(namespace);
                }
            }
        });
    }

    /** 这个名字空间的说明;没有登记是 null。 */
    public static synchronized String guide(String namespace) {
        return GUIDES.get(namespace);
    }

    /** 登记了说明的名字空间,按名字排序。 */
    public static synchronized List<String> guideNamespaces() {
        return List.copyOf(GUIDES.keySet());
    }

    /** 全部函数,名字空间的与库的,按全名排序。 */
    public static synchronized List<ApiFunction> functions() {
        List<ApiFunction> out = new ArrayList<>(FUNCTIONS.values());
        LIBRARIES.values().forEach(library -> out.addAll(library.functions()));
        out.sort(java.util.Comparator.comparing(ApiFunction::fullName));
        return out;
    }

    /** 挂在这个名字空间的表上的函数,按名字。 */
    public static synchronized List<ApiFunction> functionsIn(String namespace) {
        return FUNCTIONS.values().stream().filter(f -> f.namespace().equals(namespace)).toList();
    }

    /** 登记了的库,按全名排序。 */
    public static synchronized List<Library> libraries() {
        return List.copyOf(LIBRARIES.values());
    }

    /** 一个名字空间下的库,按名字。 */
    public static synchronized List<Library> librariesIn(String namespace) {
        return LIBRARIES.values().stream().filter(l -> l.namespace().equals(namespace)).toList();
    }

    /** 这个全名的库({@code plugin.shape});没有是 null。 */
    public static synchronized Library library(String fullName) {
        return LIBRARIES.get(fullName);
    }

    /** 这个全名的函数({@code plugin.dig}、{@code plugin.shape.cyl});没有是 null。 */
    public static synchronized ApiFunction function(String fullName) {
        ApiFunction fn = FUNCTIONS.get(fullName);
        if (fn != null) {
            return fn;
        }
        int dot = fullName.lastIndexOf('.');
        Library library = dot < 0 ? null : LIBRARIES.get(fullName.substring(0, dot));
        return library == null ? null : library.function(fullName.substring(dot + 1));
    }

    /** 登记了函数或库的名字空间,按名字排序。 */
    public static synchronized List<String> namespaces() {
        java.util.Set<String> out = new java.util.TreeSet<>();
        FUNCTIONS.values().forEach(f -> out.add(f.namespace()));
        LIBRARIES.values().forEach(l -> out.add(l.namespace()));
        return List.copyOf(out);
    }

    /**
     * 脚本里能调的:每个登记了的函数一个,加上模块。由登记表现算,不另记一份。
     *
     * @param modules 模块从哪来:她的那一份,或只读随模组发布的文字时只有内置那一层
     */
    public static ScriptCatalog catalog(ScriptCatalog.ModuleSource modules) {
        Map<String, Map<String, ScriptCatalog.Function>> tables = new TreeMap<>();
        for (ApiFunction fn : functions()) {
            tables.computeIfAbsent(fn.table(), t -> new TreeMap<>()).put(fn.name(), fn.script());
        }
        return new ScriptCatalog(tables, modules, LuaCodecs.classes());
    }
}
