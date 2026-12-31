package com.dwinovo.numen.oauth;

import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/** {@code application/x-www-form-urlencoded}(UTF-8)的编码与解码:授权网址的查询串、令牌请求的请求体、回调的查询串都走这里。 */
public final class FormCodec {

    private FormCodec() {}

    public static String encode(Map<String, String> params) {
        StringBuilder out = new StringBuilder();
        params.forEach((name, value) -> {
            if (out.length() > 0) {
                out.append('&');
            }
            out.append(URLEncoder.encode(name, StandardCharsets.UTF_8)).append('=')
                    .append(URLEncoder.encode(value, StandardCharsets.UTF_8));
        });
        return out.toString();
    }

    /** 回调参数有重名就拒绝;没有 {@code =} 的当作值为空。非法的百分号转义抛 {@link IllegalArgumentException}。 */
    public static Map<String, String> decode(String form) {
        Map<String, String> out = new LinkedHashMap<>();
        for (String pair : form.split("&")) {
            if (pair.isEmpty()) {
                continue;
            }
            int eq = pair.indexOf('=');
            String name = URLDecoder.decode(eq < 0 ? pair : pair.substring(0, eq), StandardCharsets.UTF_8);
            String value = eq < 0 ? "" : URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8);
            if (out.putIfAbsent(name, value) != null) {
                throw new IllegalArgumentException("Duplicate form parameter");
            }
        }
        return out;
    }

    /** 给网址加查询参数,网址自带的查询串原样保留(RFC 6749 §3.1)。 */
    public static String appendQuery(String url, Map<String, String> params) {
        return url + (url.contains("?") ? "&" : "?") + encode(params);
    }
}
