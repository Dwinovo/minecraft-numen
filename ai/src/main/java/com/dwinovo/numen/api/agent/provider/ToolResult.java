package com.dwinovo.numen.api.agent.provider;

import java.util.List;

/**
 * 一条工具结果交给协议实现时的样子:模型读的文字加要发的图。文字里已经包含"这张图没发成"的说明,
 * {@code pictures} 里只有真要发的。
 *
 * @param toolCallId 这条结果回答的调用 id
 * @param text       交给模型的文字
 * @param pictures   要随这条结果发出的图,按顺序
 */
public record ToolResult(String toolCallId, String text, List<Picture> pictures) {

    public ToolResult {
        pictures = List.copyOf(pictures);
    }

    /** 只有文字的结果。 */
    public static ToolResult text(String toolCallId, String text) {
        return new ToolResult(toolCallId, text, List.of());
    }
}
