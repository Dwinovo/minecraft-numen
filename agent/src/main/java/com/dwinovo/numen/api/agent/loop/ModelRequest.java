package com.dwinovo.numen.api.agent.loop;

import com.dwinovo.numen.api.agent.llm.ConvoState;
import com.dwinovo.numen.api.agent.provider.IToolSpec;
import com.dwinovo.numen.api.agent.catalog.ThinkingLevel;

import java.util.Collection;
import java.util.List;

/**
 * 发给模型的一次请求。
 *
 * @param messages     历史如实记录的样子(协议配对由 {@code ProtocolView} 在发出前统一做)
 * @param tools        随请求发出完整定义的工具;空 = 这次不带工具(压缩、目标评估)
 * @param maxOutputTokens 本次请求的独立输出预算;0 沿用端点设置,正数只能收紧上限
 * @param thinking 本次请求的思考档位;null 沿用端点设置,不支持的档位仍由现有 ThinkingPlan 决定
 * @param systemPrompt 系统提示
 *                     与 {@code messages} 出自同一份快照:派发这次回复里的调用时照它放行,不另算一份
 */
public record ModelRequest(List<ConvoState.Msg> messages,
                           Collection<? extends IToolSpec> tools,
                           String systemPrompt, int maxOutputTokens, ThinkingLevel thinking) {
    public ModelRequest {
        if (maxOutputTokens < 0) throw new IllegalArgumentException("negative output budget");
    }

    /** Zero leaves the endpoint's ordinary generation budget unchanged. */
    public ModelRequest(List<ConvoState.Msg> messages, Collection<? extends IToolSpec> tools, String systemPrompt) {
        this(messages, tools, systemPrompt, 0, null);
    }

    public ModelRequest(List<ConvoState.Msg> messages, Collection<? extends IToolSpec> tools,
                        String systemPrompt, int maxOutputTokens) {
        this(messages, tools, systemPrompt, maxOutputTokens, null);
    }
}
