package com.dwinovo.numen.api.library;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Markdown 文件开头的元信息:{@code ---} 包起来的几行 {@code 键: 值},后面是正文。库里的 {@code .md} 条目(人设、技能的 {@code SKILL.md})
 * 与她的札记用的都是这一种写法,解析只在这里一处。
 *
 * <p>只认单行的 {@code 键: 值}:没有嵌套、数组、多行字符串——这些文件的元信息只有几个纯文字的字段,不为它引入 YAML 库。
 *
 * <pre>
 * 文件   ::= 元信息? 正文
 * 元信息 ::= "---" 换行 (键 ":" 值 换行)* "---" 换行
 * 值     ::= 到行尾的文字(去掉首尾空白,外面成对的单引号或双引号去掉)
 * </pre>
 *
 * <ul>
 *   <li>没有元信息:元信息是空的,整份都是正文;</li>
 *   <li>开了 {@code ---} 没关上:当作没有元信息;</li>
 *   <li>元信息里没有 {@code :} 的行跳过;同一个键写了两次,后一个算数(同 YAML)。</li>
 * </ul>
 * 读出来的键按文件里的次序排,{@link #write} 照这个次序写回去。
 */
public final class FrontMatter {

    private static final String DELIMITER = "---";

    private FrontMatter() {}

    /** @param frontmatter 元信息,按文件里的次序 */
    public record Parsed(Map<String, String> frontmatter, String content) {}

    public static Parsed parse(String raw) {
        if (raw == null || raw.isEmpty()) {
            return new Parsed(Map.of(), "");
        }
        String[] lines = raw.replace("\r\n", "\n").replace("\r", "\n").split("\n", -1);
        if (lines.length == 0 || !DELIMITER.equals(lines[0].trim())) {
            return new Parsed(Map.of(), raw);
        }
        Map<String, String> fm = new LinkedHashMap<>();
        int i = 1;
        boolean closed = false;
        while (i < lines.length) {
            String line = lines[i];
            if (DELIMITER.equals(line.trim())) {
                closed = true;
                i++;
                break;
            }
            int colon = line.indexOf(':');
            if (colon > 0) {
                String key = line.substring(0, colon).trim();
                String value = stripQuotes(line.substring(colon + 1).trim());
                if (!key.isEmpty()) {
                    fm.put(key, value);
                }
            }
            i++;
        }
        if (!closed) {
            return new Parsed(Map.of(), raw);
        }
        // 正文从关上的那一行之后原样接起来(split 带 -1,结尾的空行也留着)
        StringBuilder body = new StringBuilder();
        for (int j = i; j < lines.length; j++) {
            if (j > i) body.append('\n');
            body.append(lines[j]);
        }
        return new Parsed(fm, body.toString());
    }

    /** 写成文件:有元信息就是 {@code ---} 包起来的几行 {@code 键: 值}、一个空行,再接正文;没有元信息就只有正文。 */
    public static String write(Map<String, String> frontmatter, String content) {
        if (frontmatter.isEmpty()) {
            return content;
        }
        StringBuilder out = new StringBuilder(DELIMITER).append('\n');
        frontmatter.forEach((key, value) -> out.append(key).append(": ").append(value).append('\n'));
        return out.append(DELIMITER).append("\n\n").append(content).toString();
    }

    private static String stripQuotes(String v) {
        if (v.length() >= 2) {
            char first = v.charAt(0);
            char last = v.charAt(v.length() - 1);
            if ((first == '"' && last == '"') || (first == '\'' && last == '\'')) {
                return v.substring(1, v.length() - 1);
            }
        }
        return v;
    }
}
