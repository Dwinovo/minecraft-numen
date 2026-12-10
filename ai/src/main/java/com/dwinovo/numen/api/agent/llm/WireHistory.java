package com.dwinovo.numen.api.agent.llm;

import com.dwinovo.numen.api.ai.AiLog;
import com.dwinovo.numen.api.agent.provider.LlmProvider;
import com.dwinovo.numen.api.agent.provider.Picture;
import com.dwinovo.numen.api.agent.provider.ToolResult;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;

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
        for (ConvoState.Msg m : sendable) {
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
}
