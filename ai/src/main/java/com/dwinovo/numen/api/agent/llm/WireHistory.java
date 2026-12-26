package com.dwinovo.numen.api.agent.llm;

import com.dwinovo.numen.api.ai.AiLog;
import com.dwinovo.numen.api.agent.llm.ConvoState.Msg;
import com.dwinovo.numen.api.agent.provider.LlmToolCall;
import com.dwinovo.numen.api.agent.provider.LlmProvider;
import com.dwinovo.numen.api.agent.provider.Picture;
import com.dwinovo.numen.api.agent.provider.ToolResult;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * 历史变成线格式消息——全仓唯一算"工具结果与主人的话交给模型的是什么"的地方:文字({@link ToolOutcome#modelText})加按引用取来的图。
 * 输入是 {@link ProtocolView#forWire} 之后的序列;一条助手回复之后连续的几条工具结果一次交给协议实现,
 * 图摆在哪由协议自己的规矩定。同样的历史每次算出同样的消息:图的字节只来自取图的口,从不在这里重新编码。
 *
 * <p>发不成图的地方是一句字,加在那条结果的文字后面另起一行,不让请求失败:型号不收图,或这张图的字节取不到
 * (工具结果与主人消息各有自己的一句)。
 */
final class WireHistory {

    /** 型号不收图时代替图的一句话。 */
    static final String NO_VISION = "(tool image omitted: model does not support images)";
    /** 字节取不到时代替图的一句话。 */
    static final String PICTURE_GONE = "(tool image omitted: the picture is no longer available)";
    /** 主人消息上的图,型号不收图时的那一句。 */
    static final String USER_NO_VISION = "(attached image omitted: model does not support images)";
    /** 主人消息上的图取不到时的那一句。 */
    static final String USER_PICTURE_GONE = "(attached image omitted: the picture is no longer available)";

    private WireHistory() {}

    static List<JsonObject> of(List<ConvoState.Msg> sendable, LlmProvider provider, LlmEndpoint endpoint,
                               Pictures pictures) {
        List<JsonObject> wire = new ArrayList<>(sendable.size());
        List<ToolResult> run = new ArrayList<>();
        for (ConvoState.Msg m : foldRepeated(sendable)) {
            if (!(m instanceof ConvoState.Msg.Tool)) {
                flush(wire, run, provider);
            }
            if (m instanceof ConvoState.Msg.Tool t) {
                run.add(toolResult(t, endpoint.model().images(), pictures));
            } else if (m instanceof ConvoState.Msg.User u) {
                wire.add(userMessage(u, provider, endpoint.model().images(), pictures));
            } else if (m instanceof ConvoState.Msg.Assistant a) {
                wire.addAll(endpoint.assistantWireItems(a.turn()));
            } else if (m instanceof ConvoState.Msg.Halt h) {
                throw new IllegalStateException(
                        "ProtocolView.forWire never emits Halt: " + h.reason());
            }
        }
        flush(wire, run, provider);
        return wire;
    }

    private static void flush(List<JsonObject> wire, List<ToolResult> run, LlmProvider provider) {
        if (!run.isEmpty()) {
            wire.addAll(provider.buildToolResultMessages(run));
            run.clear();
        }
    }

    private static ToolResult toolResult(ConvoState.Msg.Tool t, boolean modelSeesImages, Pictures pictures) {
        StringBuilder text = new StringBuilder(ToolOutcome.modelText(t.content()));
        List<PictureRef> refs = ToolOutcome.pictures(t.content());
        List<Picture> attached = new ArrayList<>();
        if (!refs.isEmpty() && !modelSeesImages) {
            text.append('\n').append(NO_VISION);
        } else {
            for (PictureRef ref : refs) {
                Picture picture = pictures.get(ref.id());
                if (picture == null) {
                    AiLog.LOG.warn("[numen-llm] picture {} of tool result {} is no longer available", ref.id(),
                            t.toolCallId());
                    text.append('\n').append(PICTURE_GONE);
                } else {
                    attached.add(picture);
                }
            }
        }
        return new ToolResult(t.toolCallId(), text.toString(), attached);
    }

    /** 主人的话:文字后面按引用取图;型号不收图或字节取不到时,那里是一句字。 */
    private static JsonObject userMessage(ConvoState.Msg.User u, LlmProvider provider, boolean modelSeesImages,
                                          Pictures pictures) {
        StringBuilder text = new StringBuilder(u.content() == null ? "" : u.content());
        List<Picture> attached = new ArrayList<>();
        if (!u.pictures().isEmpty() && !modelSeesImages) {
            note(text, USER_NO_VISION);
        } else {
            for (PictureRef ref : u.pictures()) {
                Picture picture = pictures.get(ref.id());
                if (picture == null) {
                    AiLog.LOG.warn("[numen-llm] picture {} attached to the owner's message is no longer available",
                            ref.id());
                    note(text, USER_PICTURE_GONE);
                } else {
                    attached.add(picture);
                }
            }
        }
        return provider.buildUserMessage(text.toString(), attached);
    }

    /** 一句话另起一行接在正文后面;正文为空就不留空行(纯图消息)。 */
    private static void note(StringBuilder text, String note) {
        if (!text.isEmpty()) {
            text.append('\n');
        }
        text.append(note);
    }

    private static final Pattern OK = Pattern.compile("ok · ([0-9]+ calls?) · [0-9]+ s");

    /** 只在这次请求里引用已有的全文。工具仍然照常执行，每一个调用 id 都有自己的答复。 */
    static List<Msg> foldRepeated(List<Msg> messages) {
        var calls = new HashMap<String, LlmToolCall>();
        LlmToolCall previous = null;
        String full = null;
        List<Msg> copy = null;
        for (int i = 0; i < messages.size(); i++) {
            Msg message = messages.get(i);
            if (message instanceof Msg.Assistant assistant) {
                calls.clear();
                for (var call : assistant.turn().toolCalls()) calls.put(call.id(), call);
            } else if (message instanceof Msg.Tool tool) {
                LlmToolCall call = calls.remove(tool.toolCallId());
                String result = tool.content();
                String text = result != null && result.length() >= 256
                        ? ToolOutcome.plainSuccessText(result) : null;
                if (text != null && full != null && call != null && previous != null
                        && call.name().equals(previous.name()) && Objects.equals(call.arguments(), previous.arguments())) {
                    String shorter = reference(text, full);
                    if (shorter != null) {
                        if (copy == null) copy = new ArrayList<>(messages);
                        copy.set(i, new Msg.Tool(tool.toolCallId(), ToolOutcome.success(shorter)));
                    }
                }
                previous = call;
                full = text;
            } else {
                calls.clear();
                previous = null;
                full = null;
            }
        }
        return copy == null ? messages : copy;
    }

    private static String reference(String text, String full) {
        if (text.length() < 256 || text.contains("\nstderr:\n") || text.contains("<skill_content ")
                || text.contains("<functions expanded=") || text.contains("[Tool result shortened.")) return null;
        if (!text.startsWith("ok · ")) {
            return text.equals(full) ? "[Successful result identical to the preceding call with the same arguments.]" : null;
        }
        // 程序回执第一行的耗时可以不同，调用次数和其余内容必须一样。
        int end = text.indexOf('\n');
        int split = full.indexOf('\n');
        if (end < 0 || end > 120 || split < 0 || split > 120 || text.length() - end != full.length() - split
                || !text.regionMatches(end, full, split, text.length() - end)) return null;
        String head = text.substring(0, end);
        var now = OK.matcher(head);
        var before = OK.matcher(full.substring(0, split));
        if (!now.matches() || !before.matches() || !now.group(1).equals(before.group(1))) return null;
        return head + "\n[Data identical to the last full result in this series. This call ran too.]";
    }
}
