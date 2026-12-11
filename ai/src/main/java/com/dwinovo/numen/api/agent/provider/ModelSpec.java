package com.dwinovo.numen.api.agent.provider;

import com.dwinovo.numen.api.agent.catalog.ThinkingTable;

/**
 * 一次请求里和型号有关的部分:协议实现编请求时需要知道的全部。
 *
 * @param id          型号 id(请求体里的 {@code model})
 * @param thinking    思考档位表;目录里查不到的型号是 {@link ThinkingTable#AUTO_ONLY}
 * @param temperature 型号收不收 {@code temperature};目录查不到按收处理(温度是玩家主动设的)
 * @param images      型号收不收图;目录里查不到按不收(发了图被拒,整个请求就失败,而占位的字只是少看一张图)
 */
public record ModelSpec(String id, ThinkingTable thinking, boolean temperature, boolean images) {}
