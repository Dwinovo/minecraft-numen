package com.dwinovo.numen.api.agent.loop;

import com.dwinovo.numen.api.agent.llm.ConvoState;
import com.dwinovo.numen.api.agent.llm.Pictures;
import com.dwinovo.numen.api.agent.llm.ThinkingBudget;
import com.dwinovo.numen.api.agent.provider.IToolSpec;

import java.util.Collection;
import java.util.List;

/**
 * 发给模型的一次请求。
 *
 * @param messages     历史如实记录的样子(协议配对由 {@code ProtocolView} 在发出前统一做)
 * @param tools        随请求发出完整定义的工具;空 = 这次不带工具(压缩、目标评估)
 * @param systemPrompt 系统提示
 *                     与 {@code messages} 出自同一份快照:派发这次回复里的调用时照它放行,不另算一份
 * @param budget 这一轮的处境。仅选择了自适应思考的档案使用。
 * @param pictures     历史里工具结果引用的图从哪取字节;历史里没有图的请求(压缩、目标评估)用 {@link Pictures#NONE}
 */
public record ModelRequest(List<ConvoState.Msg> messages,
                           Collection<? extends IToolSpec> tools,
                           String systemPrompt,
                           Pictures pictures,
                           ThinkingBudget budget) {

    public ModelRequest(List<ConvoState.Msg> messages, Collection<? extends IToolSpec> tools, String systemPrompt,
                        Pictures pictures) {
        this(messages, tools, systemPrompt, pictures, ThinkingBudget.NORMAL);
    }

    public ModelRequest withBudget(ThinkingBudget selected) {
        return new ModelRequest(messages, tools, systemPrompt, pictures, selected);
    }

    /** 历史里没有图的请求。 */
    public ModelRequest(List<ConvoState.Msg> messages, Collection<? extends IToolSpec> tools, String systemPrompt) {
        this(messages, tools, systemPrompt, Pictures.NONE);
    }
}
