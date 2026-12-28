package com.dwinovo.numen.api.agent.llm;

import com.dwinovo.numen.api.agent.llm.ConvoState.Msg;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** 对协议配对后的请求副本分批裁剪。只挪动每四条回执的边界，避免每轮都改写请求的缓存前缀。 */
final class HistoryProjection {
    private HistoryProjection() {}

    private static final int BATCH = 4;
    private static final int KEEP = 8;
    private static final int LIMIT = 600;
    private static final Pattern PROGRAM = Pattern.compile("ok · [0-9]+ calls? · [0-9]+ s\\n");

    static List<Msg> apply(List<Msg> messages) {
        int count = 0;
        for (Msg msg : messages) {
            if (msg instanceof Msg.Tool) count++;
        }
        int left = Math.max(0, (count - KEEP) / BATCH) * BATCH;
        List<Msg> copy = null;
        for (int i = 0; left > 0; i++) {
            if (!(messages.get(i) instanceof Msg.Tool tool)) continue;
            left--;
            String result = tool.content();
            if (result == null || result.length() <= LIMIT) continue;
            String text = ToolOutcome.plainSuccessText(result);
            // 只缩短成功的程序回执。保留附图、接口说明和技能全文，也不动透传的原始工具文本。
            if (text == null || text.length() <= LIMIT || !PROGRAM.matcher(text).lookingAt()
                    || text.contains("<functions expanded=") || text.contains("<skill_content ")) continue;
            if (copy == null) copy = new ArrayList<>(messages);
            copy.set(i, new Msg.Tool(tool.toolCallId(), ToolOutcome.success(shortenedText(text, LIMIT))));
        }
        return copy == null ? messages : List.copyOf(copy);
    }

    // 大段 stderr 会把最后实际交付的数量挤出窗口。留首行、部分动作账和结尾摘要。
    private static String shortenedText(String text, int limit) {
        if (text.length() <= limit) return text;
        String marker = "\n[Tool result shortened. Request details if needed.]";
        int returned = text.lastIndexOf("\nreturned: ");
        if (limit >= 240 && text.contains("\nstderr:\n") && returned >= limit / 2) {
            int end = text.indexOf("\nstdout:\n", returned);
            if (end < 0) end = text.length();
            String summary = text.substring(returned, end);
            String tail = shorten(summary, limit / 3, " [partial]");
            if (returned > limit - marker.length() - tail.length()) marker += tail;
        }
        return shorten(text, limit, marker);
    }

    /** 连省略标记也计入长度。UTF-16 的代理对不能从中间切开。 */
    private static String shorten(String text, int limit, String marker) {
        if (text.length() <= limit) return text;
        int cut = limit - marker.length();
        if (Character.isHighSurrogate(text.charAt(cut - 1))) cut--;
        return text.substring(0, cut) + marker;
    }
}
