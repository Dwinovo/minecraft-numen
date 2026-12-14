package com.dwinovo.numen.api.agent.llm;

/**
 * 她这一轮不开口的说法 {@code PASS}:怎么写、怎么认都只在这一处,系统提示里教她的、循环认的、流式时先扣着不放的都从这里取。
 *
 * <p>为什么要有这个词:工具结果之后模型几乎总要输出点什么,让它交一个空回复它做不到,于是硬凑一句没用的话。给它一句意思是
 * "没什么要说的"的话,它就不用凑了。整句回复只有这个词才算不开口;夹在别的话里的照原样当话说,不替她删。
 *
 * <p>这个词只有字母:标点会跟着对话的语言变样(说中文时括号、句号写成全角),字母不会。认的时候不分大小写,两头不是字母也不是
 * 数字的(空白、标点、排版记号)都不算话:模型常把它写成 {@code Pass.}、{@code **PASS**}、{@code (pass)}。
 */
public final class PassMarkup {

    /** 整句回复只有它,就是这一轮不开口。 */
    public static final String WORD = "PASS";

    private PassMarkup() {}

    /** 这句回复是不是不开口:去掉两头不算话的、不分大小写,正好是 {@link #WORD}。 */
    public static boolean is(String content) {
        return content != null && WORD.equalsIgnoreCase(bare(content));
    }

    /** 去掉两头不是字母也不是数字的字符。 */
    private static String bare(String text) {
        int from = 0, to = text.length();
        while (from < to && !Character.isLetterOrDigit(text.charAt(from))) {
            from++;
        }
        while (to > from && !Character.isLetterOrDigit(text.charAt(to - 1))) {
            to--;
        }
        return text.substring(from, to);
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
            // 还没吐完那个词(是它的开头),或者已经是它、后面只跟着不算话的:都还可能是不开口
            String soFar = bare(held.toString());
            if (WORD.regionMatches(true, 0, soFar, 0, soFar.length())) {
                return "";
            }
            open = true;
            return held.toString();
        }
    }
}
