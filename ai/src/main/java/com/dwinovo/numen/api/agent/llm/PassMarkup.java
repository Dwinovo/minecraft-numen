package com.dwinovo.numen.api.agent.llm;

import java.text.Normalizer;
import java.util.Locale;

/**
 * 她这一轮不开口的说法 {@code (pass)}:怎么写、怎么认都只在这一处,系统提示里教她的、循环认的、流式时先扣着不放的都从这里取。
 *
 * <p>为什么要有这个词:工具结果之后模型几乎总要输出点什么,让它交一个空回复它做不到,于是硬凑一句没用的话。给它一句意思是
 * "没什么要说的"的话,它就不用凑了。整句回复只有这个词才算不开口;夹在别的话里的照原样当话说,不替她删。
 *
 * <p>认的时候不计较大小写,也不计较两头裹着的空白与排版记号(星号、下划线、反引号、引号、句点、叹号):模型常把它写成
 * {@code (Pass)}、{@code **(pass)**}、{@code (pass).}。全角与半角是同一个字:说中文时模型把它写成 {@code （pass）}。
 * 括号要有:单独一个 pass 可能就是她要说的话。
 */
public final class PassMarkup {

    /** 整句回复只有它,就是这一轮不开口。 */
    public static final String WORD = "(pass)";

    /** 裹在那个词两头、不算话的字符:排版记号、引号、句点、叹号。空白另算。 */
    private static final String WRAPPING = "*_`\"'.!";

    private PassMarkup() {}

    /** 这句回复是不是不开口:去掉两头裹着的东西、不分大小写,正好是 {@link #WORD}。 */
    public static boolean is(String content) {
        return content != null && WORD.equals(bare(content));
    }

    /** 全角半角归成一种写法(NFKC),去掉两头的空白与裹着的记号,转成小写。 */
    private static String bare(String content) {
        String text = Normalizer.normalize(content, Normalizer.Form.NFKC);
        int from = 0, to = text.length();
        while (from < to && wraps(text.charAt(from))) {
            from++;
        }
        while (to > from && wraps(text.charAt(to - 1))) {
            to--;
        }
        return text.substring(from, to).toLowerCase(Locale.ROOT);
    }

    private static boolean wraps(char c) {
        return Character.isWhitespace(c) || WRAPPING.indexOf(c) >= 0;
    }

    /**
     * 流式吐字时的闸:回复还可能是 {@link #WORD} 的时候先扣着不往外放(不然面板和头顶会闪一下这个词),一看出不是就把扣着的
     * 连同新来的一起放出去。一次模型调用一个。
     */
    public static final class Gate {

        private final StringBuilder held = new StringBuilder();
        private boolean open;

        /** @return 这一段来了之后可以往外放的字;还扣着是空串 */
        public String feed(String delta) {
            if (delta == null || delta.isEmpty()) {
                return "";
            }
            if (open) {
                return delta;
            }
            held.append(delta);
            // 还没吐完那个词(是它的开头),或者已经是它、后面只跟着裹着的记号:都还可能是不开口
            if (WORD.startsWith(bare(held.toString()))) {
                return "";
            }
            open = true;
            return held.toString();
        }
    }
}
