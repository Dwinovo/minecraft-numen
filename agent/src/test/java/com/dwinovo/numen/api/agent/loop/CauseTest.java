package com.dwinovo.numen.api.agent.loop;

import com.dwinovo.numen.api.agent.http.LlmHttpException;
import com.dwinovo.numen.api.agent.http.LlmStreamException;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CompletionException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 一次模型调用抛出来的错归成哪个原因码。 */
class CauseTest {

    @Test
    void aStreamThatFailedAfterItStartedCarriesTheVendorsWords() {
        Cause cause = Cause.fromError(new CompletionException(new LlmStreamException("server_error: overloaded")));

        assertEquals(Cause.of(Cause.STREAM_FAILED, "server_error: overloaded"), cause);
        assertEquals("the reply broke off midway: server_error: overloaded", cause.forModel());
    }

    /** 服务商说上下文超长(各家措辞不同,或是 413)是一个独立的原因码,内核据此整理再试;限流字眼像超长也不算。 */
    @Test
    void aProviderSayingTheContextIsTooLongIsItsOwnCause() {
        for (String body : new String[] {
                "{\"error\":{\"message\":\"prompt is too long: 213462 tokens > 200000 maximum\"}}",
                "{\"error\":{\"message\":\"Your input exceeds the context window of this model\"}}",
                "{\"error\":{\"message\":\"This endpoint's maximum context length is 131072 tokens.\"}}",
                "Input length (265330) exceeds model's maximum context length (262144)."}) {
            Cause cause = Cause.fromError(new CompletionException(new LlmHttpException(400, body, "api.example")));
            assertEquals(Cause.CONTEXT_OVERFLOW, cause.code(), body);
        }
        assertEquals(Cause.CONTEXT_OVERFLOW,
                Cause.fromError(new LlmHttpException(413, "", "api.example")).code(), "413 一律是请求太大");
        assertEquals(Cause.RATE_LIMITED, Cause.fromError(new LlmHttpException(429,
                "{\"error\":{\"message\":\"Rate limit reached: too many tokens per minute\"}}", "api.openai.com")).code());
        assertEquals(Cause.BAD_REQUEST, Cause.fromError(new LlmHttpException(400,
                "{\"error\":{\"message\":\"temperature is not supported\"}}", "api.example")).code());
    }

    /** 余额或额度用完是一个独立的原因码:402 一律算,429 借道的认厂家的话(OpenAI 的 insufficient_quota),流里报的也认。 */
    @Test
    void aProviderSayingTheAccountIsOutOfMoneyIsItsOwnCause() {
        Cause openai = Cause.fromError(new LlmHttpException(429,
                "{\"error\":{\"message\":\"You exceeded your current quota, please check your plan and billing details.\","
                        + "\"type\":\"insufficient_quota\",\"code\":\"insufficient_quota\"}}", "api.openai.com"));
        assertEquals(Cause.QUOTA_EXHAUSTED, openai.code());
        assertEquals("the account has run out of balance or quota · api.openai.com replied: "
                + "You exceeded your current quota, please check your plan and billing details.", openai.forModel());
        assertEquals(Cause.QUOTA_EXHAUSTED, Cause.fromError(new LlmHttpException(402,
                "{\"error\":{\"message\":\"Insufficient Balance\"}}", "api.deepseek.com")).code(), "402 一律是没钱");
        assertEquals(Cause.QUOTA_EXHAUSTED, Cause.fromError(new LlmHttpException(429,
                "{\"error\":{\"code\":\"1308\",\"message\":\"已达到 5 小时的使用上限\"}}", "open.bigmodel.cn")).code());
        assertEquals(Cause.QUOTA_EXHAUSTED,
                Cause.fromError(new LlmStreamException("insufficient_quota: out of credits")).code());
        assertEquals(Cause.RATE_LIMITED, Cause.fromError(new LlmHttpException(429,
                "{\"error\":{\"message\":\"Rate limit reached for requests\"}}", "api.openai.com")).code());
    }

    /** 重不重试只看原因是不是一时的:连不上、服务端出错、限流、中途断掉是;没钱、密钥不对、请求被拒、超长不是。 */
    @Test
    void onlyPassingFailuresAreWorthAnotherTry() {
        for (String code : new String[] {Cause.NETWORK, Cause.SERVER_ERROR, Cause.RATE_LIMITED, Cause.STREAM_FAILED}) {
            assertTrue(Cause.of(code).transientFailure(), code);
        }
        for (String code : new String[] {Cause.QUOTA_EXHAUSTED, Cause.UNAUTHORIZED, Cause.NOT_FOUND, Cause.BAD_REQUEST,
                Cause.CONTEXT_OVERFLOW, Cause.NO_KEY}) {
            assertFalse(Cause.of(code).transientFailure(), code);
        }
    }

    @Test
    void anHttpRefusalStillSortsByStatus() {
        Cause cause = Cause.fromError(new CompletionException(new LlmHttpException(429, "{}", "api.openai.com")));

        assertEquals(Cause.RATE_LIMITED, cause.code());
    }
}
