package com.dwinovo.numen.mcp.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 一台接进来的 MCP 服务器怎么连:一个 JSON 文件的内容,文件名就是服务器的名字,里面是——
 *
 * <ul>
 *   <li>{@code url} — 服务器的 Streamable HTTP 地址,必填(只有这一种传输,见 {@link ClientTransport})。</li>
 *   <li>{@code headers} — 每个请求都带的请求头。</li>
 *   <li>{@code service} — 这台服务器用钥匙串里哪个服务的 key:有就作为 {@code Authorization: Bearer} 带上
 *       (先找主人的钥匙串、再找服主的)。key 不写在条目里。</li>
 *   <li>{@code client_id} — 这台服务器要登录(OAuth)时用的客户端 ID;写了就用它,不写就按规范的顺序找(见 {@code auth} 包)。</li>
 *   <li>{@code enabled} — 连不连(缺省连)。这是条目主人的开关;玩家对别人的条目关掉它只对自己生效,记在他的偏好里。</li>
 *   <li>{@code connect_timeout_seconds} / {@code call_timeout_seconds}。</li>
 * </ul>
 *
 * @param name 库里的名字(文件名),不在文件正文里
 */
public record McpServerSpec(
        String name,
        String url,
        Map<String, String> headers,
        String service,
        String clientId,
        boolean enabled,
        int connectTimeoutSeconds,
        int callTimeoutSeconds) {

    /** 一个条目文件的正文读成服务器;{@code name} 是文件名。写法不对抛 {@link RuntimeException},没有地址抛 {@link IllegalArgumentException}。 */
    public static McpServerSpec read(String name, String json) {
        return parse(name, JsonParser.parseString(json).getAsJsonObject());
    }

    /** 请求体或条目文件里的一台服务器;{@code name} 是库里的名字。没有地址抛 {@link IllegalArgumentException}。 */
    public static McpServerSpec parse(String name, JsonObject o) {
        String url = strOr(o, "url", "");
        if (url.isBlank()) {
            throw new IllegalArgumentException("an MCP server needs a url");
        }
        return new McpServerSpec(
                name,
                url,
                map(o, "headers"),
                strOr(o, "service", ""),
                strOr(o, "client_id", ""),
                !o.has("enabled") || o.get("enabled").getAsBoolean(),
                o.has("connect_timeout_seconds") ? o.get("connect_timeout_seconds").getAsInt() : 20,
                o.has("call_timeout_seconds") ? o.get("call_timeout_seconds").getAsInt() : 120);
    }

    /** 条目文件的正文:{@link #toJson} 不含名字的那一份。 */
    public String write() {
        JsonObject o = toJson();
        o.remove("name");
        return o.toString();
    }

    /** 同一台服务器,开关换成 {@code enabled}。 */
    public McpServerSpec withEnabled(boolean enabled) {
        return new McpServerSpec(name, url, headers, service, clientId, enabled,
                connectTimeoutSeconds, callTimeoutSeconds);
    }

    public JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("name", name);
        o.addProperty("url", url);
        o.add("headers", strMapToJson(headers));
        if (!service.isBlank()) {
            o.addProperty("service", service);
        }
        if (!clientId.isBlank()) {
            o.addProperty("client_id", clientId);
        }
        o.addProperty("enabled", enabled);
        o.addProperty("connect_timeout_seconds", connectTimeoutSeconds);
        o.addProperty("call_timeout_seconds", callTimeoutSeconds);
        return o;
    }

    private static JsonObject strMapToJson(Map<String, String> m) {
        JsonObject o = new JsonObject();
        if (m != null) m.forEach(o::addProperty);
        return o;
    }

    private static Map<String, String> map(JsonObject o, String key) {
        Map<String, String> out = new LinkedHashMap<>();
        if (o.has(key) && o.get(key).isJsonObject()) {
            for (Map.Entry<String, JsonElement> e : o.getAsJsonObject(key).entrySet()) {
                if (!e.getValue().isJsonNull()) out.put(e.getKey(), e.getValue().getAsString());
            }
        }
        return Map.copyOf(out);
    }

    private static String strOr(JsonObject o, String key, String fallback) {
        JsonElement el = o.get(key);
        return el == null || el.isJsonNull() ? fallback : el.getAsString();
    }
}
