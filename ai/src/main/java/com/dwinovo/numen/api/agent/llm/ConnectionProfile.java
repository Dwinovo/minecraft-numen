package com.dwinovo.numen.api.agent.llm;

import com.dwinovo.numen.api.agent.catalog.ThinkingLevel;
import com.google.gson.JsonObject;

/**
 * 玩家为一个模型连接填的全部东西——档案的内容。能力(上下文、思考档位的可选项、协议、缺省地址)
 * 一律不在这里,由 {@link EndpointResolver} 到目录里查;这里只有玩家主动填的值,
 * 空 / 0 / null 都是"没填"。
 *
 * @param provider        厂家 id(models.dev 的 id),或 {@value #CUSTOM}(自定义厂家)
 * @param protocol        协议({@code chat}/{@code responses}/{@code anthropic});空 = 随目录
 * @param model           型号 id
 * @param apiKey          密钥(原样存,用时由 {@link LlmEndpoint} 去首尾空白)
 * @param baseUrl         接口地址覆盖;空 = 目录里的缺省
 * @param proxy           代理 {@code host:port};空 = 跟随全局设置
 * @param thinking        思考档位;{@link ThinkingLevel#AUTO} = 没选(什么思考参数都不发)。型号加档位合起来才是"一个模型",
 *                        所以它是档案的一项,要另一个强度就另建一份档案;这个型号不提供的档位发请求时按自动
 *                        ({@link com.dwinovo.numen.api.agent.provider.ThinkingPlan#stepFor})
 * @param ctx             上下文长度覆盖(token);0 = 随目录
 * @param temperature     温度;null = 不发
 * @param maxTokens       输出上限(token);0 = 不发
 * @param compat          兼容项覆盖(键见 {@link com.dwinovo.numen.api.agent.provider.Compats});null = 全用缺省
 * @param reserveTokens   整理记忆的预留(token):上下文超过 窗口 − 预留 就整理;0 = 缺省({@link EndpointResolver#DEFAULT_RESERVE_TOKENS})
 * @param keepRecentTokens 整理时原文保留的近段预算(token);0 = 缺省({@link EndpointResolver#DEFAULT_KEEP_RECENT_TOKENS})
 * @param customThinking  自定义思考值(字符串);空 = 关。只在目录查不到型号时生效,写法见 {@link CustomThinking};
 *                        目录里的型号永远按目录的思考档位表走
 */
public record ConnectionProfile(String provider, String protocol, String model, String apiKey, String baseUrl,
                                String proxy, ThinkingLevel thinking, int ctx, Double temperature,
                                int maxTokens, JsonObject compat, int reserveTokens, int keepRecentTokens,
                                String customThinking) {

    public ConnectionProfile {
        thinking = thinking == null ? ThinkingLevel.AUTO : thinking;
        customThinking = customThinking == null ? "" : customThinking;
    }

    /** 自定义厂家:不在目录里,地址和协议全由档案给。 */
    public static final String CUSTOM = "custom";

    /** 换掉接口地址覆盖的副本(空 = 用目录缺省)。 */
    public ConnectionProfile withBaseUrl(String baseUrl) {
        return new ConnectionProfile(provider, protocol, model, apiKey, baseUrl, proxy, thinking, ctx,
                temperature, maxTokens, compat, reserveTokens, keepRecentTokens, customThinking);
    }

    /** 换掉密钥的副本。 */
    public ConnectionProfile withApiKey(String apiKey) {
        return new ConnectionProfile(provider, protocol, model, apiKey, baseUrl, proxy, thinking, ctx,
                temperature, maxTokens, compat, reserveTokens, keepRecentTokens, customThinking);
    }

    /** 换掉思考档位的副本。 */
    public ConnectionProfile withThinking(ThinkingLevel thinking) {
        return new ConnectionProfile(provider, protocol, model, apiKey, baseUrl, proxy, thinking, ctx,
                temperature, maxTokens, compat, reserveTokens, keepRecentTokens, customThinking);
    }

    /** 换掉自定义思考值的副本(空 = 关)。 */
    public ConnectionProfile withCustomThinking(String customThinking) {
        return new ConnectionProfile(provider, protocol, model, apiKey, baseUrl, proxy, thinking, ctx,
                temperature, maxTokens, compat, reserveTokens, keepRecentTokens, customThinking);
    }
}
