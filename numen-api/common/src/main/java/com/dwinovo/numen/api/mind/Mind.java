package com.dwinovo.numen.api.mind;

import com.dwinovo.numen.api.agent.catalog.ThinkingLevel;
import com.dwinovo.numen.api.agent.http.CancelToken;
import com.dwinovo.numen.api.agent.llm.LlmEndpoint;
import com.dwinovo.numen.api.agent.loop.Cause;
import com.dwinovo.numen.api.agent.loop.ModelOutcome;
import com.dwinovo.numen.api.agent.loop.ModelPort;
import com.dwinovo.numen.api.agent.loop.ModelRequest;
import com.dwinovo.numen.api.library.EntryId;

import java.util.UUID;
import java.util.function.Consumer;

/**
 * 大脑怎么跟模型说话:同伴绑的档案(条目的 id)进来,端点、可不可用、发请求都在这一侧。产品里是
 * {@link LlmMind}(档案在她的创建者这台电脑的库里解析,用他的 key);GameTest 给脚本化的一个。
 *
 * <p>回调可以在任何线程上交回——循环自己把它切回服务端主线程。
 */
public interface Mind {

    /**
     * 绑的档案现在发不了请求的理由(没绑、没填 key、没地址);{@code null} = 能发。
     *
     * @param provider 她绑的档案;没绑是 {@code null}
     */
    Cause unavailable(EntryId provider);

    /**
     * 这份档案此刻解析出的端点:窗口、模型、思考档位都从它取。
     *
     * @param level 她自己的思考档位(住在她的绑定文件里,不在档案里)
     */
    LlmEndpoint endpoint(EntryId provider, ThinkingLevel level);

    /**
     * 发一次请求。结果没被取消就恰好交回一次,失败也是一个值({@link ModelOutcome.Failed}),不抛;
     * {@code cancel} 取消之后一个回调都不再来。
     *
     * @param companion 日志里认这次调用是谁的
     */
    void ask(EntryId provider, ThinkingLevel level, UUID companion, ModelRequest request, CancelToken cancel,
             Consumer<ModelPort.Delta> onDelta, Consumer<ModelOutcome> onDone);
}
