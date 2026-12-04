package com.dwinovo.numen.api.agent.inbox;

import java.util.Locale;
import java.util.Set;

/** 输入路由,不另调模型。只把明确控制语句当命令,其余原文留给同伴理解。 */
public final class MessagePolicy {
    public enum Mode { QUEUE, NOW, PAUSE, RESUME, CANCEL }
    public record Message(Mode mode, String text) {}

    private static final Set<String> PAUSE = Set.of("停止", "停下", "停下任务", "停止任务", "暂停", "暂停任务",
            "先停一下", "/stop", "/pause");
    private static final Set<String> RESUME = Set.of("继续任务", "恢复任务", "/resume");
    private static final Set<String> CANCEL = Set.of("取消任务", "取消当前任务", "/cancel");
    private static final Set<String> QUESTIONS = Set.of("你在干什么", "你要去干什么", "你在做什么",
            "你要去哪", "你要去哪里");

    private MessagePolicy() {}

    public static Message parse(String text) {
        String raw = text == null ? "" : text.strip();
        String command = raw.toLowerCase(Locale.ROOT).replaceFirst("[。！？!?]+$", "");
        if (PAUSE.contains(command)) return new Message(Mode.PAUSE, raw);
        if (RESUME.contains(command)) return new Message(Mode.RESUME, raw);
        if (CANCEL.contains(command)) return new Message(Mode.CANCEL, raw);
        if (raw.startsWith("/now ")) return new Message(Mode.NOW, raw.substring(5).strip());
        if (raw.startsWith("/queue ")) return new Message(Mode.QUEUE, raw.substring(7).strip());
        String lead = raw.split("[？?，,。]", 2)[0];
        if (QUESTIONS.contains(command) || QUESTIONS.contains(lead) || raw.startsWith("先过来") || raw.startsWith("你先过来")
                || raw.startsWith("先别挖") || raw.startsWith("先别打")) {
            return new Message(Mode.NOW, raw);
        }
        return new Message(Mode.QUEUE, raw);
    }
}
