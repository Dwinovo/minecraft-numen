package com.dwinovo.numen.script.lua;

import com.dwinovo.lua.LuaSandbox;

import java.util.List;
import java.util.Map;

/**
 * 一个值写成给模型读的样子:紧凑的 JSON,整个写出,不按项数、深度或文字长度折叠。{@code print} 一张表、程序 {@code return} 的值、
 * 错误值里的表,进回执前都经这一处,所以一个值在哪里都是同一个样子。纯函数,不认识 Numen 的任何概念;回执一栏的总字数上限在
 * {@link com.dwinovo.numen.script.ScriptLimits},只在那里截断。
 *
 * <p>名字到值的表写成对象(按迭代顺序),列表写成数组;Lua 的空表分不出是列表还是表,一律写 {@code []}。数的写法同 {@code print}
 * ({@link LuaSandbox#number}:整数不带小数点,不写科学计数法);JSON 写不了 NaN 与无穷,写成字符串 {@code "nan"}、{@code "inf"}、
 * {@code "-inf"}。显示 Lua 代码的地方(参数错误里"该这样写"的示例)不经这里,那是给她照着写的字面量,见 {@link LuaEngine#literal}。
 */
final class LuaDisplay {

    private LuaDisplay() {}

    /** 一个值(null、布尔、数、字符串、列表、名字到值的表)的 JSON。 */
    static String of(Object value) {
        StringBuilder out = new StringBuilder();
        write(value, out);
        return out.toString();
    }

    private static void write(Object value, StringBuilder out) {
        if (value == null) {
            out.append("null");
        } else if (value instanceof String s) {
            text(s, out);
        } else if (value instanceof Double d) {
            number(d, out);
        } else if (value instanceof Number n) {
            out.append(n);
        } else if (value instanceof Boolean b) {
            out.append(b);
        } else if (value instanceof List<?> list) {
            out.append('[');
            boolean first = true;
            for (Object item : list) {
                if (!first) {
                    out.append(',');
                }
                first = false;
                write(item, out);
            }
            out.append(']');
        } else if (value instanceof Map<?, ?> map && map.isEmpty()) {
            out.append("[]");
        } else if (value instanceof Map<?, ?> map) {
            out.append('{');
            boolean first = true;
            for (Map.Entry<?, ?> e : map.entrySet()) {
                if (!first) {
                    out.append(',');
                }
                first = false;
                text(String.valueOf(e.getKey()), out);
                out.append(':');
                write(e.getValue(), out);
            }
            out.append('}');
        } else {
            throw new IllegalArgumentException("cannot write " + value + " as JSON");
        }
    }

    private static void number(double d, StringBuilder out) {
        if (Double.isNaN(d)) {
            out.append("\"nan\"");
        } else if (Double.isInfinite(d)) {
            out.append(d > 0 ? "\"inf\"" : "\"-inf\"");
        } else {
            out.append(LuaSandbox.number(d));
        }
    }

    /** 一段文字写成 JSON 字符串:引号、反斜杠与控制字符转义,别的原样。 */
    private static void text(String s, StringBuilder out) {
        out.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                case '\b' -> out.append("\\b");
                case '\f' -> out.append("\\f");
                default -> {
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        out.append('"');
    }
}
