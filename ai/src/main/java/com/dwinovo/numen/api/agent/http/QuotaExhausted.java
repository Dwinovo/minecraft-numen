package com.dwinovo.numen.api.agent.http;

import java.util.List;
import java.util.regex.Pattern;

/**
 * 服务商说"账户的余额或额度用完了"的那些话(照 pi 的 {@code NON_RETRYABLE_PROVIDER_LIMIT_ERROR_PATTERN} 收的那一份)。
 * 这是账户的状态,不是一时的拥堵:有的厂家借用 429(OpenAI 的 {@code insufficient_quota}),重试只会原样再被拒一次,
 * 所以认出来就不重试,把原话交给主人。
 */
public final class QuotaExhausted {

    private QuotaExhausted() {}

    private static final List<Pattern> EXHAUSTED = List.of(
            p("GoUsageLimitError"),                                          // OpenCode Go 订阅的额度
            p("FreeUsageLimitError"),                                        // OpenCode 免费档的额度
            p("Monthly usage limit reached"),                                // OpenCode Go 月额度
            p("available balance"),                                          // OpenCode Go:额度用完后让用余额
            p("insufficient_quota"),                                         // OpenAI 的额度/账单错误码
            p("out of budget"),
            p("quota exceeded"),
            p("billing"),
            p("\"code\"\\s*:\\s*\"?1308(?![0-9])"));                         // 智谱 / Z.ai:套餐额度用完

    private static Pattern p(String regex) {
        return Pattern.compile(regex, Pattern.CASE_INSENSITIVE);
    }

    /** 这次失败是不是账户没钱或额度用完:HTTP 402(Payment Required)一律算,其余看厂家的原话。 */
    public static boolean is(LlmHttpException failure) {
        if (failure.statusCode() == 402) {
            return true;
        }
        return is(failure.responseBody());
    }

    /** 厂家的这句话(或整个错误体)是不是在说余额或额度用完。 */
    public static boolean is(String providerWords) {
        if (providerWords == null || providerWords.isBlank()) {
            return false;
        }
        for (Pattern exhausted : EXHAUSTED) {
            if (exhausted.matcher(providerWords).find()) {
                return true;
            }
        }
        return false;
    }
}
