package com.dwinovo.numen.api.agent.loop;

import com.dwinovo.numen.api.agent.provider.LlmToolCall;

import java.util.ArrayList;
import java.util.List;

/** 仅看本轮结束的整批回执。成功的动作可能每次都在推进，只有明确的文档查询能按重复判断。 */
final class ToolCycle {
    enum Signal { NONE, WARN, STOP }
    private static final int PERIOD = 3;
    private record Step(String name, String arguments, String result) {}
    private final List<List<Step>> history = new ArrayList<>();
    private final List<Step> batch = new ArrayList<>();
    private boolean advanced;
    private boolean warned;

    void result(LlmToolCall call, String text, boolean failed, boolean reference) {
        if (advanced) return;
        if ((!failed && !reference) || text == null || text.length() > 131072
                || call.arguments().length() > 8192 || batch.size() >= 8) {
            advanced = true;
            return;
        }
        batch.add(new Step(call.name(), call.arguments(), text));
    }

    void reset() {
        history.clear();
        batch.clear();
        advanced = false;
        warned = false;
    }

    Signal settled() {
        if (advanced || batch.isEmpty()) {
            reset();
            return Signal.NONE;
        }
        history.add(List.copyOf(batch));
        batch.clear();
        if (history.size() > 3 * PERIOD) history.remove(0);
        boolean repeats = false;
        for (int width = 1; width <= PERIOD; width++) {
            int n = history.size();
            if (n < 2 * width) break;
            var latest = history.subList(n - width, n);
            if (!latest.equals(history.subList(n - 2 * width, n - width))) continue;
            if (n >= 3 * width && latest.equals(history.subList(n - 3 * width, n - 2 * width)))
                return Signal.STOP;
            repeats = true;
        }
        boolean warn = repeats && !warned;
        warned = repeats;
        return warn ? Signal.WARN : Signal.NONE;
    }
}
