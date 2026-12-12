package com.dwinovo.numen.mcp.client.auth;

/**
 * OAuth 端点(元数据、注册、令牌)回了非 2xx,或回的东西不合格式。有 RFC 6749 §5.2 的错误对象就带着
 * {@code error} 与 {@code error_description};不是错误对象就只有 HTTP 状态码。
 */
final class OAuthException extends Exception {

    private final String error;

    OAuthException(String message, String error) {
        super(message);
        this.error = error;
    }

    OAuthException(String message) {
        this(message, null);
    }

    /** 错误对象里的 {@code error};没有错误对象是 null。 */
    String error() {
        return error;
    }
}
