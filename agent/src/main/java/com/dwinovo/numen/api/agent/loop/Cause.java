package com.dwinovo.numen.api.agent.loop;

import com.dwinovo.numen.api.agent.http.ContextOverflow;
import com.dwinovo.numen.api.agent.http.LlmHttpException;
import com.dwinovo.numen.api.agent.http.LlmStreamException;
import com.dwinovo.numen.api.agent.http.QuotaExhausted;

import java.util.List;

/**
 * 一件事为什么没成,结构化地记:原因码 + 现场的原话。内核、日志、事件里传的都是它,不传一句已经翻好的话——
 * 话是给人看的,哪种语言只有界面知道(界面把码翻成当前语言,再接上原话);给模型看的那句另走 {@link #forModel()},
 * 两句各自从码和原话生成,互不拼接。
 *
 * <p>码的定义只在这里(产生它的模块),界面的文案只在界面的语言文件里。{@code args} 是原话,顺序按码约定:
 * <ul>
 *   <li>{@code llm.*}(调用没成):{@code [HTTP 状态码(没有是 "0"), 回话的主机, 厂家的原话]},后两项可为空;
 *       {@code llm.stream_failed} 例外,只有 {@code [原话]};</li>
 *   <li>{@code endpoint.no_key}、{@code endpoint.no_url}:{@code [档案的名字]};{@code endpoint.unbound} 没有;</li>
 *   <li>{@code halt.*}(切断,见 {@link HaltReason}):死因这类现场的话,没有就空。</li>
 * </ul>
 *
 * @param code 原因码
 * @param args 现场的原话,按码约定的顺序
 */
public record Cause(String code, List<String> args) {

    public Cause {
        args = List.copyOf(args);
    }

    // ---- 模型调用没成 ----
    public static final String UNAUTHORIZED = "llm.unauthorized";
    public static final String NOT_FOUND = "llm.not_found";
    public static final String RATE_LIMITED = "llm.rate_limited";
    public static final String SERVER_ERROR = "llm.server_error";
    public static final String BAD_REQUEST = "llm.bad_request";
    /** 连不上:没有任何回话。 */
    public static final String NETWORK = "llm.network";
    /** 连接成功、回应开始了,流里却带着错误或没有收尾({@link LlmStreamException}):原话是厂家在流里说的。 */
    public static final String STREAM_FAILED = "llm.stream_failed";
    /** 服务商说上下文超长({@link com.dwinovo.numen.api.agent.http.ContextOverflow}):原话同其余 {@code llm.*}。 */
    public static final String CONTEXT_OVERFLOW = "llm.context_overflow";
    /** 服务商说账户的余额或额度用完了({@link QuotaExhausted}):原话同其余 {@code llm.*}。 */
    public static final String QUOTA_EXHAUSTED = "llm.quota_exhausted";

    public static final String TOOL_CYCLE = "local.tool_cycle";

    // ---- 发不了请求(停在 BLOCKED) ----
    public static final String UNBOUND = "endpoint.unbound";
    public static final String NO_KEY = "endpoint.no_key";
    public static final String NO_URL = "endpoint.no_url";


    /**
     * 一次模型调用抛出来的错归成哪个码:有 HTTP 回话的先认上下文超长与余额用完,其余按状态码分;流里断掉的认余额用完,
     * 其余是 {@link #STREAM_FAILED};没有回话(连不上、超时)是 {@link #NETWORK}。状态码到码的对应只在这一处。
     */
    public static Cause fromError(Throwable error) {
        Throwable cause = error;
        while (cause != null && !(cause instanceof LlmHttpException) && !(cause instanceof LlmStreamException)
                && cause.getCause() != null && cause.getCause() != cause) {
            cause = cause.getCause();
        }
        if (cause instanceof LlmStreamException stream) {
            return QuotaExhausted.is(stream.getMessage())
                    ? llm(QUOTA_EXHAUSTED, 0, "", stream.getMessage())
                    : of(STREAM_FAILED, stream.getMessage());
        }
        if (cause instanceof LlmHttpException http) {
            if (ContextOverflow.is(http)) {
                return llm(CONTEXT_OVERFLOW, http.statusCode(), http.host(), http.providerMessage());
            }
            if (QuotaExhausted.is(http)) {
                return llm(QUOTA_EXHAUSTED, http.statusCode(), http.host(), http.providerMessage());
            }
            String code = http.isUnauthorized() ? UNAUTHORIZED
                    : http.statusCode() == 404 ? NOT_FOUND
                    : http.isRateLimited() ? RATE_LIMITED
                    : http.statusCode() >= 500 ? SERVER_ERROR
                    : BAD_REQUEST;
            return llm(code, http.statusCode(), http.host(), http.providerMessage());
        }
        return of(NETWORK);
    }

    /**
     * 这一次是不是一时的故障,再试一次可能就成:连不上、服务端出错、限流、回应中途断掉(照 pi 的重试判据:暂时性的才重试,
     * 余额用完、密钥不对、请求被拒、上下文超长都是确定的,再试一样)。
     */
    public boolean transientFailure() {
        return switch (code) {
            case NETWORK, SERVER_ERROR, RATE_LIMITED, STREAM_FAILED -> true;
            default -> false;
        };
    }

    /** 只有码、没有原话。 */
    public static Cause of(String code) {
        return new Cause(code, List.of());
    }

    /** 带一句原话(档案名、死因)。 */
    public static Cause of(String code, String detail) {
        return new Cause(code, List.of(detail == null ? "" : detail));
    }

    /** 调用没成:状态码、回话的主机、厂家的原话(都可以没有)。 */
    public static Cause llm(String code, int status, String host, String reply) {
        return new Cause(code, List.of(String.valueOf(status), host == null ? "" : host, reply == null ? "" : reply));
    }

    /** 第 {@code i} 条原话;没有是空串。 */
    public String arg(int i) {
        return i < args.size() ? args.get(i) : "";
    }

    /**
     * 给模型看的那句:这一次为什么没成。从码和原话直接生成,不经过给人看的文案。
     * 日志也用它(日志不分语言)。
     */
    public String forModel() {
        String what = switch (code) {
            case UNAUTHORIZED -> "the API key is invalid";
            case NOT_FOUND -> "wrong address or no such model";
            case RATE_LIMITED -> "rate limited";
            case SERVER_ERROR -> "the provider had a server error";
            case BAD_REQUEST -> "the request was rejected (HTTP " + arg(0) + ")";
            case NETWORK -> "cannot connect";
            case STREAM_FAILED -> "the reply broke off midway: " + arg(0);
            case CONTEXT_OVERFLOW -> "the context exceeds the model's window";
            case TOOL_CYCLE -> "identical failed actions or reference lookups repeated three times";
            case QUOTA_EXHAUSTED -> "the account has run out of balance or quota";
            case UNBOUND -> "no model profile is bound";
            case NO_KEY -> "the model profile has no API key";
            case NO_URL -> "the model profile has no address";
            default -> code;
        };
        if (code.startsWith("llm.") && !arg(2).isEmpty()) {
            return what + " · " + arg(1) + " replied: " + arg(2);
        }
        return what;
    }
}
