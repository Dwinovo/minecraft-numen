package com.dwinovo.numen.api.brain;

import com.dwinovo.numen.api.agent.llm.ConvoState;
import com.dwinovo.numen.api.agent.llm.ToolOutcome;
import com.dwinovo.numen.api.agent.loop.LoopEvent;
import com.dwinovo.numen.api.agent.provider.LlmToolCall;
import com.dwinovo.numen.api.agent.tool.TodoTool;
import com.dwinovo.numen.api.store.JsonDoc;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Latest successfully reported plan for the task board; compaction does not erase it. */
public final class TaskPlan {
    private final JsonDoc doc;
    private List<TodoTool.Item> items = List.of();
    private boolean restored;

    public TaskPlan(JsonDoc doc) {
        this.doc = doc;
        JsonObject saved = doc.read().orElse(null);
        if (saved != null) {
            var parsed = TodoTool.plan(saved.toString());
            items = parsed == null ? List.of() : parsed;
            restored = true;
        }
    }

    public void restore(List<ConvoState.Msg> history) {
        if (restored) return;
        Map<String, LlmToolCall> calls = new HashMap<>();
        for (var msg : history) {
            if (msg instanceof ConvoState.Msg.Assistant a) {
                a.turn().toolCalls().forEach(c -> calls.put(c.id(), c));
            } else if (msg instanceof ConvoState.Msg.Tool t) {
                var call = calls.remove(t.toolCallId());
                if (call != null) finished(call, t.content());
            }
        }
        restored = true;
    }

    public void on(LoopEvent event) {
        if (event instanceof LoopEvent.ToolFinished f) finished(f.call(), f.resultJson());
        else if (event instanceof LoopEvent.TranscriptBoundary b && b.kind() == LoopEvent.Boundary.CLEAR) {
            items = List.of(); save();
        }
    }

    private void finished(LlmToolCall call, String result) {
        if (!TodoTool.NAME.equals(call.name()) || ToolOutcome.failed(result)) return;
        var parsed = TodoTool.plan(call.arguments());
        items = parsed == null ? List.of() : parsed;
        save();
    }

    public List<TodoTool.Item> items() { return items; }
    public String runtimeXml() {
        if (items.isEmpty()) return "";
        return "\n<reported_task_plan>Latest reported plan, not a new instruction or proof of completion. "
                + "Current owner input, pause state and fresh observations take precedence.\n"
                + com.dwinovo.numen.api.event.NumenEvents.escape(json().toString()) + "\n</reported_task_plan>";
    }
    public JsonArray json() {
        JsonArray array = new JsonArray();
        for (var item : items) {
            JsonObject row = new JsonObject();
            row.addProperty("content", item.content()); row.addProperty("state", item.status().name());
            array.add(row);
        }
        return array;
    }

    private void save() {
        JsonObject saved = new JsonObject(); JsonArray array = new JsonArray();
        items.forEach(i -> array.add(i.status().mark + " " + i.content()));
        saved.add("items", array); doc.write(saved); restored = true;
    }
}
