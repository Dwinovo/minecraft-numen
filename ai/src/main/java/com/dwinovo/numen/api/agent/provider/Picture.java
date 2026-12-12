package com.dwinovo.numen.api.agent.provider;

/**
 * 一张要发给模型的图:媒体类型(如 {@code image/png})加原始字节。同一张图每次发出去都是同一份字节
 * (编码只在存下它的那一次做),请求体因此逐字节稳定。
 */
public record Picture(String mediaType, byte[] data) {

    /** {@code data:<媒体类型>;base64,<字节>}:Chat 与 Responses 的图片地址写法。 */
    String dataUrl() {
        return "data:" + mediaType + ";base64," + java.util.Base64.getEncoder().encodeToString(data);
    }
}
