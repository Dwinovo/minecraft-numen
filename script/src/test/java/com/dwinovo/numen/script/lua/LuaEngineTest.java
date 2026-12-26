package com.dwinovo.numen.script.lua;

import com.dwinovo.numen.script.ScriptCatalog;
import com.dwinovo.numen.script.ScriptRun;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Lua 这一种语言接到脚本层:API 函数在调用处交出一次调用、拿到结局接着跑;成功返回回执的数据(声明了返回项的是那一项,没有数据是
 * nil)、失败抛错误值({@code kind}、{@code message}、{@code hint}……,tostring 可读);撞上 Lua 自己的名字加 {@code _};停下时脚本
 * 线程放手;模块按名字直接用、用到才装,模块函数调到的记在脚本里调它的那一行;只读不跑时记下调了哪些函数;跑完交出返回值。
 */
class LuaEngineTest {

    /** 和 move 组同名的模块:给 move 加一个函数,调两个宿主函数。 */
    private static final String WALK = """
            -- Walking helpers.
            local M = {}

            -- Plan a walk to a place, then walk it.
            function M.to(place, opts)
              return minecraft.move.go(numen.route.plan({to = place}))
            end

            local function helper() end
            function M.sweep(a, b) end
            return M
            """;

    /** 模块来源:一张名字到正文的表,每次问都读它此刻的样子。 */
    private static final Map<String, String> MODULES = new java.util.concurrent.ConcurrentHashMap<>(Map.of(
            "minecraft.move", WALK, "my.greet", "-- Greetings.\nlocal M = {}\nfunction M.hi() return 'hi' end\nreturn M"));

    /** 一个测试用的函数:按顺序的对象不限,{@code options} 是选项表里能写的名字,返回 {@code returns}。 */
    private static ScriptCatalog.Function fn(com.dwinovo.numen.script.ScriptType returns, String... options) {
        return new ScriptCatalog.Function(Integer.MAX_VALUE, java.util.Set.of(options), ScriptCatalog.Kind.VALUE,
                returns, null);
    }

    private static final com.dwinovo.numen.script.ScriptType ANY =
            new com.dwinovo.numen.script.ScriptType.Simple("table");

    private static final ScriptCatalog CATALOG = new ScriptCatalog(Map.of(
            "minecraft.work", Map.of("dig", fn(ANY, "count"), "collect", fn(ANY)),
            "minecraft.move", Map.of("go", fn(ANY)),
            "numen.route", Map.of("plan", fn(ANY, "arrive", "range")),
            "minecraft.scan", Map.of("blocks", fn(ANY), "sight", fn(com.dwinovo.numen.script.ScriptType.BOOLEAN))),
            new ScriptCatalog.ModuleSource() {
                @Override
                public String code(String name) {
                    return MODULES.get(name);
                }

                @Override
                public List<String> names() {
                    return MODULES.keySet().stream().sorted().toList();
                }
            }, Map.of());

    private static final LuaEngine LUA = new LuaEngine();

    private final List<String> printed = Collections.synchronizedList(new ArrayList<>());

    private ScriptRun run(String code) {
        return LUA.start("t", code, CATALOG, printed::add);
    }

    /** 不返回值的成功。 */
    private static ScriptRun.Result ok() {
        return ScriptRun.Result.ok(null);
    }

    private static ScriptRun.Result failed(String message) {
        return ScriptRun.Result.failed(ScriptRun.failure("failed", message, null, null, null));
    }

    /** 返回这个值的成功(JSON 写成 Lua 的值,和线上读回来的一样)。 */
    private static ScriptRun.Result value(com.google.gson.JsonElement value) {
        return ScriptRun.Result.ok(com.dwinovo.numen.script.JsonValues.toJava(value));
    }

    /** 返回一张只有一个字段的表的成功。 */
    private static ScriptRun.Result table(String key, com.google.gson.JsonElement value) {
        JsonObject table = new JsonObject();
        table.add(key, value);
        return value(table);
    }

    @Test
    void aCallIsHandedOverWhereItIsMadeAndTheScriptGoesOnWithItsResult() {
        ScriptRun run = run("""
                local r = minecraft.work.dig("ores/g3")
                print("dug: " .. r.dug)
                numen.route.plan({x = 120, y = 64, z = -35}, {arrive = "dig", range = 2})
                """);
        ScriptRun.Call first = assertInstanceOf(ScriptRun.Call.class, run.start());
        assertEquals("minecraft.work.dig", first.function());
        assertEquals(1, first.line());
        assertEquals(List.of("ores/g3"), first.args());
        assertTrue(first.options().isEmpty());

        ScriptRun.Call second = assertInstanceOf(ScriptRun.Call.class, run.resume(table("dug", new JsonPrimitive(4))));
        assertEquals(List.of("dug: 4"), printed, "脚本拿到的是数据,不是回执那句话");
        assertEquals("numen.route.plan", second.function());
        assertEquals(3, second.line());
        assertEquals(List.of(Map.of("x", 120L, "y", 64L, "z", -35L)), second.args());
        assertEquals(Map.of("arrive", "dig", "range", 2L), second.options());

        assertTrue(assertInstanceOf(ScriptRun.Done.class, run.resume(ok())).ok());
    }

    @Test
    void aModuleFunctionCallsTheApiFromTheScriptsOwnLine() {
        ScriptRun run = run("""
                local x = 1
                local r = minecraft.move.to("home")
                return {walked = r}
                """);
        ScriptRun.Call plan = assertInstanceOf(ScriptRun.Call.class, run.start());
        assertEquals("numen.route.plan", plan.function());
        assertEquals(2, plan.line(), "模块函数里的调用记在脚本里调它的那一行");
        ScriptRun.Call go = assertInstanceOf(ScriptRun.Call.class, run.resume(ok()));
        assertEquals("minecraft.move.go", go.function());
        assertEquals(2, go.line());
        ScriptRun.Done done = assertInstanceOf(ScriptRun.Done.class, run.resume(table("route", new JsonPrimitive("home"))));
        assertTrue(done.ok());
        assertEquals(Map.of("walked", Map.of("route", "home")), done.value(), "跑完交出 return 的值");
    }

    @Test
    void theFunctionsAModuleDefinesComeWithTheCommentsAboveThem() {
        List<com.dwinovo.numen.script.ScriptEngine.Defined> defined = LUA.functions("minecraft.move", WALK);
        assertEquals(List.of(
                new com.dwinovo.numen.script.ScriptEngine.Defined("minecraft.move.to", List.of("place", "opts"),
                        List.of("-- Plan a walk to a place, then walk it.")),
                new com.dwinovo.numen.script.ScriptEngine.Defined("minecraft.move.sweep", List.of("a", "b"), List.of())),
                defined);
        assertEquals("Plan a walk to a place, then walk it.", LUA.summaryOf(defined.get(0)));
    }

    @Test
    void readingWithoutRunningListsTheCallsAndTheirArguments() {
        List<ScriptRun.Call> calls = LUA.calls("example", """
                minecraft.work.dig("ores", {count = 2})
                minecraft.move.to({x = 1, y = 2, z = 3}, {arrive = "use"})
                """, CATALOG).calls();
        assertEquals(2, calls.size());
        assertEquals("minecraft.work.dig", calls.get(0).function());
        assertEquals(Map.of("count", 2L), calls.get(0).options());
        assertEquals("minecraft.move", calls.get(1).table(), "模块函数记成它自己的那一次调用,不进它的正文");
        assertEquals("to", calls.get(1).name());
        assertEquals(List.of(Map.of("x", 1L, "y", 2L, "z", 3L)), calls.get(1).args());
        assertThrows(IllegalArgumentException.class, () -> LUA.calls("example", "minecraft.work.dig(", CATALOG),
                "语法错读不通");
        com.dwinovo.numen.script.ScriptEngine.Reading stopped = LUA.calls("example", """
                minecraft.work.dig("ores")
                for _, c in ipairs(minecraft.scan.blocks("iron_ore")) do minecraft.work.dig(c.blocks) end
                """, CATALOG);
        assertEquals(2, stopped.calls().size(), "停下之前调到的照记");
        assertTrue(stopped.error() != null, "拿返回值往下算的写法跑到那儿停下,说出原因");
        assertTrue(LUA.calls("example", "nope.dig()", CATALOG).error() != null);
        assertNull(LUA.calls("example", "minecraft.work.collect()", CATALOG).error());
    }

    @Test
    void aSucceedingCallReturnsItsDataAndAFailingOneRaisesAtTheCall() {
        ScriptRun run = run("""
                local r = minecraft.work.collect()
                print(r.picked, r.kinds[2])
                local ok, err = pcall(function() minecraft.work.dig("ores") end)
                print(ok, err.kind, err.fn, tostring(err))
                minecraft.work.dig("ores")
                """);
        run.start();
        JsonObject picked = new JsonObject();
        picked.addProperty("picked", 3);
        JsonArray kinds = new JsonArray();
        kinds.add("raw_iron");
        kinds.add("cobblestone");
        picked.add("kinds", kinds);
        run.resume(value(picked));
        run.resume(failed("out of reach"));
        ScriptRun.Done done = assertInstanceOf(ScriptRun.Done.class, run.resume(failed("out of reach")));
        assertEquals(List.of("3\tcobblestone", "false\tfailed\tminecraft.work.dig\tminecraft.work.dig: failed — out of reach"), printed);
        assertFalse(done.ok());
        assertEquals(5, done.line());
        assertEquals("minecraft.work.dig: failed — out of reach", done.error());
        assertEquals("failed", done.failure().get("kind"));
    }

    /**
     * 回执数据里收起来的字段({@link com.dwinovo.numen.script.JsonValues#FOLDED} 下的):脚本照常读得到,{@code pairs} 数不到,
     * 返回出去、印出来都不带它——一条路的每一步不把回执撑满。
     */
    @Test
    void aFoldedFieldIsReadButNotListedOrReturned() {
        ScriptRun run = run("""
                local r = minecraft.work.collect()
                local n = 0
                for k in pairs(r) do n = n + 1 end
                print(#r.path, r.path[1].move, n)
                return r
                """);
        run.start();
        JsonObject step = new JsonObject();
        step.addProperty("move", "walk");
        JsonArray path = new JsonArray();
        path.add(step);
        JsonObject folded = new JsonObject();
        folded.add("path", path);
        JsonObject data = new JsonObject();
        data.addProperty("picked", 3);
        data.add(com.dwinovo.numen.script.JsonValues.FOLDED, folded);
        ScriptRun.Done done = assertInstanceOf(ScriptRun.Done.class, run.resume(value(data)));
        assertTrue(done.ok(), done.error());
        assertEquals(List.of("1\twalk\t1"), printed);
        assertEquals(Map.of("picked", 3L), done.value(), "返回出去的只有表自己的字段");
    }

    /** 失败的种类与下一步跟着错误值走:脚本按 kind 分支,hint 照抄,失败时的数据在 data 里;tostring 一并写出 hint。 */
    @Test
    void aFailureCarriesItsKindHintAndData() {
        ScriptRun run = run("""
                local ok, err = pcall(minecraft.work.dig, "ores")
                if err.kind == "out_of_reach" then print(err.hint, err.data.nearest.x) end
                print(tostring(err))
                """);
        run.start();
        JsonObject nearest = new JsonObject();
        nearest.addProperty("x", 7);
        JsonObject data = new JsonObject();
        data.add("nearest", nearest);
        assertTrue(assertInstanceOf(ScriptRun.Done.class, run.resume(ScriptRun.Result.failed(ScriptRun.failure(
                "out_of_reach", "too far", "minecraft.move.to({x = 7, y = 12, z = 3}, {arrive = \"dig\"})", null,
                com.dwinovo.numen.script.JsonValues.toJava(data))))).ok());
        assertEquals(List.of("minecraft.move.to({x = 7, y = 12, z = 3}, {arrive = \"dig\"})\t7",
                "minecraft.work.dig: out_of_reach — too far\nhint: minecraft.move.to({x = 7, y = 12, z = 3}, {arrive = \"dig\"})"), printed);
    }

    /** 不返回值的成功是 nil。 */
    @Test
    void aCallWithoutAValueReturnsNil() {
        ScriptRun run = run("print(minecraft.work.collect() == nil)");
        run.start();
        assertTrue(assertInstanceOf(ScriptRun.Done.class, run.resume(ok())).ok());
        assertEquals(List.of("true"), printed);
    }

    /** raise 抛同一种错误值;没接住时整段的错误值就是它,带上它的 kind。 */
    @Test
    void raiseThrowsTheSameKindOfErrorValue() {
        ScriptRun.Done done = assertInstanceOf(ScriptRun.Done.class,
                run("raise(\"stuck\", \"went round in circles\", \"build.left(\\\"house\\\")\", {left = 3})").start());
        assertFalse(done.ok());
        assertEquals("stuck", done.failure().get("kind"));
        assertEquals(Map.of("left", 3L), done.failure().get("data"));
        assertEquals("stuck — went round in circles\nhint: build.left(\"house\")", done.error());
        ScriptRun.Done wrong = assertInstanceOf(ScriptRun.Done.class, run("raise(1)").start());
        assertEquals("bad_argument", wrong.failure().get("kind"));
    }

    /** print 一张表写成 JSON,键按名字排。 */
    @Test
    void printWritesATableAsJson() {
        assertTrue(assertInstanceOf(ScriptRun.Done.class,
                run("print({pos = {z = 3, x = 1, y = 2}, name = \"iron_ore\"}, {1, 2})").start()).ok());
        assertEquals(List.of("{\"name\":\"iron_ore\",\"pos\":{\"x\":1,\"y\":2,\"z\":3}}\t[1,2]"), printed);
        printed.clear();
        assertTrue(assertInstanceOf(ScriptRun.Done.class,
                run("print({x = -10537096.5, y = 64, z = 0.00001})").start()).ok());
        assertEquals(List.of("{\"x\":-10537096.5,\"y\":64,\"z\":0.00001}"), printed, "数不写成科学计数法");
    }

    /** print 一张大表整个写出,不折叠;一段文字原样。 */
    @Test
    void printWritesABigTableWhole() {
        assertTrue(assertInstanceOf(ScriptRun.Done.class,
                run("local t = {}\nfor i = 1, 950 do t[i] = i end\nprint(t)\nprint(\"plain \" .. #t)").start()).ok());
        assertEquals("[1,2,3,", printed.get(0).substring(0, 7));
        assertTrue(printed.get(0).endsWith(",948,949,950]") && printed.get(0).contains(",475,"), printed.get(0));
        assertEquals("plain 950", printed.get(1));
    }

    /**
     * 返回值按声明的类型标出带方法的值:声明返回一串 Pos、Pos 的方法写在模块 geo.shape 里,返回的每个 Pos 都能调那里的方法;
     * 帮助里类的声明带着这些方法的签名。
     */
    @Test
    void aReturnedValueOfAClassWithMethodsCarriesThem() {
        com.dwinovo.numen.script.ScriptType.Class pos = new com.dwinovo.numen.script.ScriptType.Class("Pos",
                "A position.", null, List.of(com.dwinovo.numen.script.ScriptType.field("x",
                com.dwinovo.numen.script.ScriptType.NUMBER, null))).methodsIn("geo.shape");
        String shape = """
                -- Positions.
                local M = {}
                M.Pos = {}
                M.Pos.__index = M.Pos

                ---Twice its x.
                ---@return number
                function M.Pos:twice() return self.x * 2 end

                ---A Pos.
                ---@param x number
                ---@return Pos
                function M.pos(x) return setmetatable({x = x}, M.Pos) end
                return M
                """;
        ScriptCatalog catalog = new ScriptCatalog(Map.of("minecraft.work", Map.of("where", new ScriptCatalog.Function(
                Integer.MAX_VALUE, java.util.Set.of(), ScriptCatalog.Kind.VALUE,
                com.dwinovo.numen.script.ScriptType.listOf(pos.type()), List.of(Map.of("x", 0L))))),
                new ScriptCatalog.ModuleSource() {
                    @Override
                    public String code(String name) {
                        return name.equals("geo.shape") ? shape : null;
                    }

                    @Override
                    public List<String> names() {
                        return List.of("geo.shape");
                    }
                }, Map.of("Pos", pos));
        ScriptRun run = LUA.start("t", "local p = minecraft.work.where()[2]\nprint(p:twice())", catalog, printed::add);
        run.start();
        JsonArray found = new JsonArray();
        JsonObject one = new JsonObject();
        one.addProperty("x", 1);
        JsonObject two = new JsonObject();
        two.addProperty("x", 5);
        found.add(one);
        found.add(two);
        assertTrue(assertInstanceOf(ScriptRun.Done.class, run.resume(value(found))).ok());
        assertEquals(List.of("10"), printed);
        assertNull(LUA.calls("example", "print(minecraft.work.where()[1]:twice())", catalog).error(),
                "只读不跑时,样子也带着方法");
        String declared = LUA.classText(pos, LUA.methods("Pos", shape));
        assertTrue(declared.contains("\n---@field twice fun(self: Pos): number Twice its x."), declared);
    }

    /**
     * 模块函数与类的方法比声明的形参多给实参,当场 bad_argument(Lua 自己会悄悄丢掉):显式给的 nil 也算一个;恰好个数与少给照常;
     * 有 {@code ...} 的不限;方法的 self 不算在形参里,点调用补上 self 与冒号调用同样数。
     */
    @Test
    void moreArgumentsThanDeclaredIsBadArgument() {
        com.dwinovo.numen.script.ScriptType.Class pos = new com.dwinovo.numen.script.ScriptType.Class("Pos", "A position.",
                null, List.of(), null, "my.args");
        String module = """
                local M = {}
                M.Pos = {}
                M.Pos.__index = M.Pos
                function M.one(a) return a end
                function M.two(a, b) return b end
                function M.none() return 0 end
                function M.rest(a, ...) return select('#', ...) end
                function M.Pos:add(k) return k end
                function M.new() return setmetatable({}, M.Pos) end
                return M
                """;
        ScriptCatalog catalog = new ScriptCatalog(Map.of(), new ScriptCatalog.ModuleSource() {
            @Override
            public String code(String name) {
                return name.equals("my.args") ? module : null;
            }

            @Override
            public List<String> names() {
                return List.of("my.args");
            }
        }, Map.of("Pos", pos));
        java.util.function.Function<String, ScriptRun.Done> go = code -> assertInstanceOf(ScriptRun.Done.class,
                LUA.start("t", code, catalog, printed::add).start());

        assertTrue(go.apply("return my.args.one(1) + my.args.two(1, 2) + my.args.none()").ok(), "恰好个数照常");
        assertTrue(go.apply("return my.args.two(1)").ok(), "少给照常");
        assertEquals(5L, go.apply("return my.args.rest(1, 2, 3, 4, 5, 6)").value(), "有 ... 的不限");

        ScriptRun.Done extra = go.apply("my.args.one(1, {count = 20})");
        assertFalse(extra.ok());
        assertEquals("bad_argument", extra.failure().get("kind"));
        assertEquals("my.args.one", extra.failure().get("fn"));
        assertEquals("takes 1 argument(s), got 2\nusage: my.args.one(a)", extra.failure().get("message"));
        assertEquals("ApiSearch with query \"select:my.args.one\"", extra.failure().get("hint"));
        assertEquals("takes no arguments, got 1\nusage: my.args.none()",
                go.apply("my.args.none(1)").failure().get("message"));
        assertFalse(go.apply("my.args.two(1, 2, nil)").ok(), "显式给的 nil 也算一个");

        assertEquals(7L, go.apply("local p = my.args.new() return p:add(7)").value(), "冒号调用:self 不算");
        assertEquals(7L, go.apply("local p = my.args.new() return p.add(p, 7)").value(), "点调用补上 self,同样数");
        ScriptRun.Done method = go.apply("local p = my.args.new() p:add(7, 8)");
        assertEquals("takes 1 argument(s), got 2\nusage: my.args.Pos:add(k)", method.failure().get("message"));
    }

    /** 一个模块 {@code my.kind} 带着注解,目录里有 Pos、Block 两个类和一个一串值的类 Cells。 */
    private static final String ANNOTATED = """
            local M = {}
            M.Pos = {}
            M.Pos.__index = M.Pos
            ---@param furnace Pos|Block
            ---@param item string
            ---@param count? integer
            ---@param opts? {fuel?: string, patience?: number}
            function M.smelt(furnace, item, count, opts) print("ran smelt") return item end
            ---@param v string|number
            function M.either(v) print("ran either") return v end
            ---@param flag boolean?
            function M.maybe(flag) print("ran maybe") return flag end
            ---@param cells Cells
            ---@param mode "a"|"b"
            ---@param by table<string, string>
            function M.shaped(cells, mode, by) print("ran shaped") return mode end
            ---@param k integer
            function M.Pos:add(k) print("ran add") return k end
            function M.new() return setmetatable({}, M.Pos) end
            ---@param a string
            ---@param ... any
            function M.rest(a, ...) print("ran rest") return a end
            ---@param a any
            ---@param f fun(): boolean
            function M.loose(a, f, g) print("ran loose") return a end
            ---@param a string
            ---@param typo integer
            function M.named(a, b) print("ran named") return a end
            return M
            """;

    private ScriptCatalog annotated() {
        com.dwinovo.numen.script.ScriptType.Class pos = new com.dwinovo.numen.script.ScriptType.Class("Pos", "A position.",
                null, List.of(), null, "my.kind");
        com.dwinovo.numen.script.ScriptType.Class block = new com.dwinovo.numen.script.ScriptType.Class("Block", "A block.",
                null, List.of());
        com.dwinovo.numen.script.ScriptType.Class cells = com.dwinovo.numen.script.ScriptType.Class.listOf("Cells", null,
                new com.dwinovo.numen.script.ScriptType.Named("Pos"));
        return new ScriptCatalog(Map.of(), new ScriptCatalog.ModuleSource() {
            @Override
            public String code(String name) {
                return name.equals("my.kind") ? ANNOTATED : null;
            }

            @Override
            public List<String> names() {
                return List.of("my.kind");
            }
        }, Map.of("Pos", pos, "Block", block, "Cells", cells));
    }

    private ScriptRun.Done call(String code) {
        return assertInstanceOf(ScriptRun.Done.class, LUA.start("t", code, annotated(), printed::add).start());
    }

    /**
     * 一个实参的种类和类型注解对不上,当场 bad_argument,说是第几个形参、注解里写的类型、给的是什么,后面一行 usage;函数体没有开始跑。
     */
    @Test
    void anArgumentOfTheWrongKindIsBadArgumentNamingTheParameter() {
        ScriptRun.Done wrong = call("my.kind.smelt(\"minecraft:raw_iron\", {fuel = \"minecraft:coal\"})");
        assertFalse(wrong.ok());
        assertEquals("bad_argument", wrong.failure().get("kind"));
        assertEquals("my.kind.smelt", wrong.failure().get("fn"));
        assertEquals("bad argument #1 'furnace' (Pos|Block expected, got string)\n"
                + "usage: my.kind.smelt(furnace, item, count, opts)", wrong.failure().get("message"));
        assertEquals("ApiSearch with query \"select:my.kind.smelt\"", wrong.failure().get("hint"));
        assertTrue(printed.isEmpty(), "the body never started");

        assertEquals("bad argument #3 'count' (integer expected, got string)\n"
                + "usage: my.kind.smelt(furnace, item, count, opts)",
                call("my.kind.smelt({}, 'a', 'x')").failure().get("message"));
        assertEquals("bad argument #4 'opts' ({fuel?: string, patience?: number} expected, got number)\n"
                + "usage: my.kind.smelt(furnace, item, count, opts)",
                call("my.kind.smelt({}, 'a', 1, 2)").failure().get("message"));
        assertEquals("bad argument #2 'mode' (\"a\"|\"b\" expected, got number)\nusage: my.kind.shaped(cells, mode, by)",
                call("my.kind.shaped({}, 5, {})").failure().get("message"));
        assertTrue(printed.isEmpty());
    }

    @Test
    void aRequiredParameterMissingOrNilIsWrongAnOptionalOneIsNot() {
        assertEquals("bad argument #2 'item' (string expected, got nil)\nusage: my.kind.smelt(furnace, item, count, opts)",
                call("my.kind.smelt({})").failure().get("message"));
        assertEquals("bad argument #1 'furnace' (Pos|Block expected, got nil)\n"
                + "usage: my.kind.smelt(furnace, item, count, opts)", call("my.kind.smelt(nil, 'a')").failure()
                .get("message"));
        assertTrue(call("my.kind.smelt({}, 'a')").ok(), "optional ones left out");
        assertTrue(call("my.kind.smelt({}, 'a', nil, nil)").ok(), "optional ones given nil");
        assertTrue(call("my.kind.maybe()").ok(), "a trailing ? on the type is nil as well");
        assertTrue(call("my.kind.maybe(true)").ok());
        assertEquals("bad argument #1 'flag' (boolean? expected, got string)\nusage: my.kind.maybe(flag)",
                call("my.kind.maybe('x')").failure().get("message"));
    }

    @Test
    void aUnionTakesEachOfItsOptionsAndAClassTakesATable() {
        assertTrue(call("my.kind.either('a')").ok());
        assertTrue(call("my.kind.either(2)").ok());
        assertEquals("bad argument #1 'v' (string|number expected, got boolean)\nusage: my.kind.either(v)",
                call("my.kind.either(true)").failure().get("message"));
        assertTrue(call("my.kind.smelt({x = 1}, 'a')").ok(), "a Pos is a table");
        assertTrue(call("my.kind.smelt(my.kind.new(), 'a')").ok(), "so is a value with methods");
        assertTrue(call("my.kind.shaped({{x = 1}, {x = 2}}, 'a', {k = 'v'})").ok(), "Cells is a list, a table to Lua");
    }

    @Test
    void aMethodsSelfIsNeitherCheckedNorCounted() {
        assertTrue(call("local p = my.kind.new() return p:add(7)").ok());
        assertTrue(call("local p = my.kind.new() return p.add(p, 7)").ok());
        ScriptRun.Done wrong = call("local p = my.kind.new() p:add('x')");
        assertEquals("bad argument #1 'k' (integer expected, got string)\nusage: my.kind.Pos:add(k)",
                wrong.failure().get("message"));
        assertEquals("takes 1 argument(s), got 2\nusage: my.kind.Pos:add(k)",
                call("local p = my.kind.new() p:add(7, 8)").failure().get("message"));
    }

    @Test
    void aFunctionWithDotsStillChecksItsLeadingParametersButNotTheCount() {
        assertTrue(call("my.kind.rest('a', 1, 2, 3)").ok());
        assertEquals("bad argument #1 'a' (string expected, got number)\nusage: my.kind.rest(a, ...)",
                call("my.kind.rest(1, 2)").failure().get("message"));
    }

    @Test
    void aParameterWithoutAnAnnotationOrWithAnUnreadableTypeIsNotChecked() {
        assertTrue(call("my.kind.loose(1, 2, 3)").ok(), "any, fun(): boolean and no annotation at all");
        assertTrue(call("my.kind.loose()").ok(), "a missing argument is fine where nothing is checked");
        assertTrue(call("my.kind.named('a', 5)").ok(), "an annotation for a name the function does not have is no check");
        assertEquals("bad argument #1 'a' (string expected, got number)\nusage: my.kind.named(a, b)",
                call("my.kind.named(1)").failure().get("message"));
    }

    @Test
    void tooManyArgumentsKeepTheirMessageOnAnAnnotatedFunction() {
        assertEquals("takes 1 argument(s), got 2\nusage: my.kind.either(v)",
                call("my.kind.either('a', 'b')").failure().get("message"));
        assertEquals("takes 4 argument(s), got 5\nusage: my.kind.smelt(furnace, item, count, opts)",
                call("my.kind.smelt({}, 'a', 1, {}, 1)").failure().get("message"));
    }

    /** 帮助里写得出的每一种类型都读得回来:{@code declared(typeText(t))} 就是 t。 */
    @Test
    void everyTypeTheHelpCanWriteReadsBackAsItself() {
        com.dwinovo.numen.script.ScriptType.Class pos = new com.dwinovo.numen.script.ScriptType.Class("Pos", null, null,
                List.of());
        com.dwinovo.numen.script.ScriptType.Class cells = com.dwinovo.numen.script.ScriptType.Class.listOf("Cells", null,
                new com.dwinovo.numen.script.ScriptType.Named("Pos"));
        ScriptCatalog catalog = new ScriptCatalog(Map.of(), ScriptCatalog.ModuleSource.NONE,
                Map.of("Pos", pos, "Cells", cells));
        com.dwinovo.numen.script.ScriptType.Named posType = new com.dwinovo.numen.script.ScriptType.Named("Pos");
        com.dwinovo.numen.script.ScriptType.Named cellsType = new com.dwinovo.numen.script.ScriptType.Named("Cells");
        List<com.dwinovo.numen.script.ScriptType> types = List.of(
                com.dwinovo.numen.script.ScriptType.INTEGER, com.dwinovo.numen.script.ScriptType.NUMBER,
                com.dwinovo.numen.script.ScriptType.STRING, com.dwinovo.numen.script.ScriptType.BOOLEAN,
                com.dwinovo.numen.script.ScriptType.NOTHING, new com.dwinovo.numen.script.ScriptType.Simple("table"),
                posType, cellsType,
                com.dwinovo.numen.script.ScriptType.listOf(com.dwinovo.numen.script.ScriptType.STRING),
                com.dwinovo.numen.script.ScriptType.listOf(com.dwinovo.numen.script.ScriptType.listOf(posType)),
                com.dwinovo.numen.script.ScriptType.listOf(com.dwinovo.numen.script.ScriptType.union(posType,
                        com.dwinovo.numen.script.ScriptType.STRING)),
                com.dwinovo.numen.script.ScriptType.union(com.dwinovo.numen.script.ScriptType.STRING, posType,
                        com.dwinovo.numen.script.ScriptType.NOTHING),
                com.dwinovo.numen.script.ScriptType.choice(List.of("a", "b")),
                com.dwinovo.numen.script.ScriptType.choice(List.of("say \"hi\"", "a|b", "back\\slash", "new\nline")),
                com.dwinovo.numen.script.ScriptType.union(com.dwinovo.numen.script.ScriptType.NUMBER,
                        com.dwinovo.numen.script.ScriptType.choice(List.of("x", "y")), posType),
                com.dwinovo.numen.script.ScriptType.mapOf(com.dwinovo.numen.script.ScriptType.STRING),
                com.dwinovo.numen.script.ScriptType.mapOf(com.dwinovo.numen.script.ScriptType.listOf(cellsType)),
                com.dwinovo.numen.script.ScriptType.table(),
                com.dwinovo.numen.script.ScriptType.table(
                        com.dwinovo.numen.script.ScriptType.optional("fuel", com.dwinovo.numen.script.ScriptType.STRING, null),
                        com.dwinovo.numen.script.ScriptType.field("at", com.dwinovo.numen.script.ScriptType.union(posType,
                                com.dwinovo.numen.script.ScriptType.listOf(posType)), null),
                        com.dwinovo.numen.script.ScriptType.field("inner", com.dwinovo.numen.script.ScriptType.table(
                                com.dwinovo.numen.script.ScriptType.optional("n", com.dwinovo.numen.script.ScriptType.NUMBER,
                                        null)), null),
                        com.dwinovo.numen.script.ScriptType.field("how", com.dwinovo.numen.script.ScriptType.mapOf(
                                com.dwinovo.numen.script.ScriptType.INTEGER), null)),
                com.dwinovo.numen.script.ScriptType.listOf(com.dwinovo.numen.script.ScriptType.table(
                        com.dwinovo.numen.script.ScriptType.field("name", com.dwinovo.numen.script.ScriptType.STRING, null))));
        for (com.dwinovo.numen.script.ScriptType type : types) {
            String text = LUA.typeText(type);
            assertEquals(type, LuaEngine.declared(text, catalog), text);
        }
    }

    @Test
    void aTypeTheReaderDoesNotKnowIsNull() {
        ScriptCatalog catalog = annotated();
        assertEquals(com.dwinovo.numen.script.ScriptType.union(com.dwinovo.numen.script.ScriptType.STRING,
                com.dwinovo.numen.script.ScriptType.NOTHING), LuaEngine.declared("string?", catalog),
                "a trailing ? is or nil");
        assertEquals(com.dwinovo.numen.script.ScriptType.union(com.dwinovo.numen.script.ScriptType.listOf(
                        new com.dwinovo.numen.script.ScriptType.Named("Pos")), com.dwinovo.numen.script.ScriptType.NOTHING),
                LuaEngine.declared("Pos[]?", catalog));
        assertNull(LuaEngine.declared("fun(): boolean", catalog));
        assertNull(LuaEngine.declared("any", catalog));
        assertNull(LuaEngine.declared("Unknown", catalog));
        assertNull(LuaEngine.declared("string|fun()", catalog), "one option it cannot read: the whole union is unreadable");
        assertNull(LuaEngine.declared("{a: any}", catalog));
        assertNull(LuaEngine.declared("table<integer, string>", catalog));
    }

    @Test
    void aDeclaredValueIsWhatTheCallReturns() {
        ScriptRun run = run("""
                for _, c in ipairs(minecraft.scan.blocks("iron_ore")) do print(c) end
                while minecraft.scan.sight("ores") do minecraft.work.dig("ores") end
                print("done")
                """);
        run.start();
        JsonArray clusters = new JsonArray();
        clusters.add("ores/g1");
        clusters.add("ores/g2");
        assertInstanceOf(ScriptRun.Call.class, run.resume(value(clusters)));
        assertInstanceOf(ScriptRun.Call.class, run.resume(value(new JsonPrimitive(true))));
        assertInstanceOf(ScriptRun.Call.class, run.resume(ok()));
        assertTrue(assertInstanceOf(ScriptRun.Done.class,
                run.resume(value(new JsonPrimitive(false)))).ok(), "没剩是 false,不是报错");
        assertEquals(List.of("ores/g1", "ores/g2", "done"), printed);
    }

    @Test
    void aFailedValueQueryRaises() {
        ScriptRun run = run("minecraft.scan.sight('nope')");
        run.start();
        ScriptRun.Done done = assertInstanceOf(ScriptRun.Done.class, run.resume(ScriptRun.Result.failed(
                ScriptRun.failure("not_found", "there is nothing named nope", "minecraft.scan.entities()", null, null))));
        assertFalse(done.ok());
        assertEquals("minecraft.scan.sight: not_found — there is nothing named nope\nhint: minecraft.scan.entities()",
                done.error());
    }

    @Test
    void aRefusedCallFailsAtTheCallWithoutRunning() {
        ScriptRun run = run("local ok, err = pcall(function() minecraft.work.dig(1, 2) end)\nprint(err.kind, tostring(err))");
        run.start();
        assertTrue(assertInstanceOf(ScriptRun.Done.class, run.refuse(new com.dwinovo.numen.script.ApiError(
                com.dwinovo.numen.script.ErrorKind.BAD_ARGUMENT, "takes 1 object, got 2", null))).ok());
        assertEquals(List.of("bad_argument\tminecraft.work.dig: bad_argument — takes 1 object, got 2"), printed);
    }

    @Test
    void namesLuaAlreadyUsesGetATrailingUnderscore() {
        assertEquals("goto_", LUA.functionName("goto"));
        assertEquals("string_", LUA.functionName("string"));
        assertEquals("dig", LUA.functionName("dig"));
        assertEquals("minecraft.move.goto_", LUA.function("minecraft.move", "goto"));
        assertEquals("minecraft.move.go", LUA.function("minecraft.move", "go"));
        assertTrue(LUA.check("t", "minecraft.move.goto(1)") != null, "goto 是保留字,原名写不出来");
        assertNull(LUA.check("t", "minecraft.move.goto_(1)"));
    }

    @Test
    void optionsGoLast() {
        ScriptRun run = run("local where = \"ores\"\nminecraft.work.dig(where, {count = 4})");
        ScriptRun.Call call = assertInstanceOf(ScriptRun.Call.class, run.start());
        assertEquals(List.of("ores"), call.args());
        assertEquals(Map.of("count", 4L), call.options());
        run.close();
    }

    @Test
    void closingAScriptThatWaitsForAResultLetsItsThreadGo() throws InterruptedException {
        ScriptRun run = run("minecraft.work.dig('ores')\nprint('never')");
        assertInstanceOf(ScriptRun.Call.class, run.start());
        run.close();
        Thread.sleep(100);
        assertTrue(printed.isEmpty());
    }

    @Test
    void theSummaryIsTheFirstCommentLine() {
        assertEquals("Dig out an area.", LUA.summary("\n-- Dig out an area.\n-- usage: mine <area>\nwork.dig(...)"));
        assertNull(LUA.summary("minecraft.work.dig('x')\n-- late comment"));
    }

    @Test
    void anEndlessLoopEndsTheRun() {
        ScriptRun.Done done = assertInstanceOf(ScriptRun.Done.class,
                run("local n = 0\nwhile true do pcall(function() n = n + 1 end) end").start());
        assertFalse(done.ok());
        assertEquals(2, done.line());
        assertTrue(done.error().contains("without calling a host function"), done.error());
    }

    /** 第 ① 层的函数与组谁都换不掉:停在那一行,种类是程序自己的运行错,说换个名字;往组里加别的名字照常。 */
    @Test
    void anApiFunctionCannotBeRedefinedButAGroupTakesNewNames() {
        ScriptRun.Done done = assertInstanceOf(ScriptRun.Done.class, run("""
                function minecraft.move.mine() return 1 end
                function minecraft.move.go() end
                """).start());
        assertFalse(done.ok());
        assertEquals(2, done.line());
        assertEquals("runtime", done.failure().get("kind"));
        assertTrue(done.error().startsWith("runtime — minecraft.move.go is built into the API"), done.error());
        ScriptRun.Done shadowed = assertInstanceOf(ScriptRun.Done.class, run("minecraft.move = {}").start());
        assertTrue(shadowed.error().contains("minecraft.move is built into the API"), shadowed.error());
    }

    @Test
    void missingNameSuggestsOnlyAnUnambiguousWordPrefix() {
        var extra = LuaEngine.missing("minecraft", "walk_to", List.of("walk", "talk")).value();
        assertEquals("no_function", extra.get("kind"));
        assertEquals("ApiSearch with query \"select:minecraft\"", extra.get("hint"));
        assertTrue(extra.get("message").toString().contains("did you mean minecraft.walk?"));
        assertTrue(LuaEngine.missing("my", "find", List.of("find_block")).getMessage().contains("my.find_block?"));
        assertFalse(LuaEngine.missing("my", "find", List.of("find_block", "find_item")).getMessage().contains("did you mean"));
        assertFalse(LuaEngine.missing("my", "walkway", List.of("walk")).getMessage().contains("did you mean"));
        assertTrue(LuaEngine.missing("my", "walk_to", List.of("walk", "walk_on")).getMessage().contains("my.walk_on?"));
    }

    /** 模块按名字直接用,用到才装;没有 require;写错的名字说有哪些模块。 */
    @Test
    void aModuleIsUsedByNameAndThereIsNoRequire() {
        assertTrue(assertInstanceOf(ScriptRun.Done.class, run("print(my.greet.hi())").start()).ok());
        assertEquals(List.of("hi"), printed);
        ScriptRun.Done required = assertInstanceOf(ScriptRun.Done.class, run("local g = require('greet')").start());
        assertEquals("no_function", required.failure().get("kind"));
        assertEquals("modules are used by name: plugin.function() or plugin.library.function()",
                required.failure().get("hint"));
        ScriptRun.Done typo = assertInstanceOf(ScriptRun.Done.class, run("my.gret.hi()").start());
        assertEquals("no_function", typo.failure().get("kind"));
        assertTrue(typo.error().contains("there is no API function or library my.gret; did you mean my.greet?"),
                typo.error());
        ScriptRun.Done space = assertInstanceOf(ScriptRun.Done.class, run("mine.greet.hi()").start());
        assertTrue(space.error().contains("there is no global, namespace or module named mine")
                && space.error().contains("minecraft.move, my.greet"), space.error());
    }

    /** 改了正文,下一次运行就是新的。 */
    @Test
    void theNextRunReadsTheModuleAsItIsNow() {
        MODULES.put("my.fresh", "local M = {}\nfunction M.v() return 1 end\nreturn M");
        try {
            assertTrue(assertInstanceOf(ScriptRun.Done.class, run("print(my.fresh.v())").start()).ok());
            MODULES.put("my.fresh", "local M = {}\nfunction M.v() return 2 end\nreturn M");
            assertTrue(assertInstanceOf(ScriptRun.Done.class, run("print(my.fresh.v())").start()).ok());
            assertEquals(List.of("1", "2"), printed);
        } finally {
            MODULES.remove("my.fresh");
        }
    }

    /** 一个模块坏了,只有用到它的程序出错。 */
    @Test
    void aBrokenModuleOnlyFailsTheProgramThatUsesIt() {
        MODULES.put("my.broken", "local M = {\nreturn M");
        try {
            assertTrue(assertInstanceOf(ScriptRun.Done.class, run("print(my.greet.hi())").start()).ok());
            ScriptRun.Done failed = assertInstanceOf(ScriptRun.Done.class, run("local x = 1\nmy.broken.go()").start());
            assertFalse(failed.ok());
            assertEquals(2, failed.line());
            assertTrue(failed.error().contains("module my.broken does not compile"), failed.error());
        } finally {
            MODULES.remove("my.broken");
        }
    }

    /** 存之前读一遍:读不通、不返回表、给第 ① 层赋值都说出来;好的是 null。名字的规矩只在一处。 */
    @Test
    void aModuleIsCheckedBeforeItIsKept() {
        assertNull(LUA.checkModule("minecraft.move", WALK, CATALOG));
        assertNull(LUA.checkModule("my.lumber", "local M = {}\nfunction M.chop() minecraft.work.dig('x') end\nreturn M", CATALOG));
        assertTrue(LUA.checkModule("my.lumber", "local M = {", CATALOG) != null);
        assertTrue(LUA.checkModule("my.lumber", "local x = 1", CATALOG).contains("not a table"));
        String redefines = LUA.checkModule("minecraft.move", "local M = {}\nfunction M.go() end\nreturn M", CATALOG);
        assertTrue(redefines.contains("minecraft.move.go is built into the API"), redefines);
        String inside = LUA.checkModule("my.lumber", "function minecraft.work.dig() end\nreturn {}", CATALOG);
        assertTrue(inside.contains("minecraft.work.dig is built into the API"), inside);
        assertNull(LUA.moduleName("my.lumber"));
        assertNull(LUA.moduleName("minecraft.move"), "和组同名是给这一组加函数");
        assertNull(LUA.moduleName("my.string"), "组那一段只要写得出来");
        assertTrue(LUA.moduleName("my-mod.x") != null);
        assertTrue(LUA.moduleName("my.end") != null);
        assertTrue(LUA.moduleName("string.x") != null, "名字空间是一个全局名");
        assertTrue(LUA.moduleName("raise.x") != null);
        assertNull(LUA.moduleName("lumber"), "一段的是一个名字空间的函数");
        assertTrue(LUA.moduleName("string") != null, "名字空间是一个全局名");
        assertTrue(LUA.moduleName("a.b.c") != null);
    }

    /** 模块名两段:路径就是名字,用到才装;外层的表定死。 */
    @Test
    void aModuleIsUsedUnderItsPath() {
        MODULES.put("my.lumber", "local M = {}\nfunction M.chop() return 'chopped' end\nreturn M");
        try {
            assertTrue(assertInstanceOf(ScriptRun.Done.class, run("print(my.lumber.chop())").start()).ok());
            assertEquals(List.of("chopped"), printed);
            ScriptRun.Done typo = assertInstanceOf(ScriptRun.Done.class, run("my.lumbr.chop()").start());
            assertTrue(typo.error().contains("there is no API function or library my.lumbr"), typo.error());
            ScriptRun.Done flat = assertInstanceOf(ScriptRun.Done.class, run("lumber.chop()").start());
            assertTrue(flat.error().contains("there is no global, namespace or module named lumber"), flat.error());
            assertNull(LUA.checkModule("my.lumber", MODULES.get("my.lumber"), CATALOG));
        } finally {
            MODULES.remove("my.lumber");
        }
    }
}
