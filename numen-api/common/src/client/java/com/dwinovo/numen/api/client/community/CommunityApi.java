package com.dwinovo.numen.api.client.community;

import com.dwinovo.numen.api.client.community.Catalog.*;
import com.dwinovo.numen.oauth.FormCodec;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;

import static com.dwinovo.numen.api.client.community.CommunityFailure.Reason.*;

/** v1 的站内请求都由这里构造。匿名读目录,不接受详情指定的任意令牌接收方。 */
public final class CommunityApi {
    public static final int MAX_PAGE = 10000;
    private static final Gson JSON = new Gson();
    private static final int JSON_LIMIT = 1024 * 1024;
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    public static final CommunityApi OFFICIAL = new CommunityApi(URI.create("https://numenai.cn"),
            URI.create("https://files.numenai.cn"));

    final URI site;
    final String resource;
    private final URI files;
    private volatile long retryAt;

    CommunityApi(URI site, URI files) {
        this.site = site;
        this.resource = site.resolve("/api/v1").toString();
        this.files = files;
    }

    public String host() { return site.getHost(); }

    public Page list(Kind kind, String search, Sort sort, int page) {
        String q = search.strip();
        if (q.length() > 80 || page < 1 || page > MAX_PAGE) throw new CommunityFailure(INVALID);
        Map<String, String> params = new LinkedHashMap<>();
        if (kind != null) params.put("kind", kind.name().toLowerCase(Locale.ROOT));
        if (!q.isEmpty()) params.put("q", q);
        params.put("sort", sort.name().toLowerCase(Locale.ROOT));
        params.put("page", Integer.toString(page));
        params.put("pageSize", "24");
        URI uri = URI.create(FormCodec.appendQuery(resource + "/resources", params));
        JsonObject fields = readJson(uri, null);
        Page result = json(fields, Page.class);
        if (result.page() != page || result.pageSize() < 1 || result.pageSize() > 48 || result.total() < 0
                || result.items() == null || result.items().size() > result.pageSize() || result.items().contains(null)) throw new CommunityFailure(INVALID);
        var items = fields.getAsJsonArray("items");
        for (int i = 0; i < result.items().size(); i++)
            result.items().get(i).validate(items.get(i).getAsJsonObject());
        return result;
    }

    private record Extra(String license, String notes, List<Link> links, Download download) {}

    /** 列表上的安装按钮只授权当时展示的版本。 */
    public Detail resolve(Card shown) {
        Detail selected = detail(shown);
        if (!selected.card().latestVersionId().equals(shown.latestVersionId()))
            throw new CommunityFailure(UNAVAILABLE);
        return selected;
    }

    /** 打开详情允许看到新版。同一版本的交付文件不可变。 */
    public Detail detail(Card shown) {
        Detail detail = detail(shown.resourceId());
        Card current = detail.card();
        if (current.kind() != shown.kind() || !current.name().equals(shown.name())
                || current.latestVersionId().equals(shown.latestVersionId())
                && !Objects.equals(current.fileName(), shown.fileName()))
            throw new CommunityFailure(INVALID);
        return detail;
    }

    public Detail detail(UUID id) {
        JsonObject fields = readJson(URI.create(resource + "/resources/" + id), null);
        Card card = json(fields, Card.class);
        card.validate(fields);
        Extra extra = json(fields, Extra.class);
        if (!id.equals(card.resourceId()) || !sameOrigin(site, card.webUrl()) || extra.license() == null
                || extra.notes() == null || extra.links() == null || extra.links().size() > 5)
            throw new CommunityFailure(INVALID);
        if (card.kind() == Kind.PLUGIN) {
            if (extra.download() != null || extra.links().isEmpty()) throw new CommunityFailure(INVALID);
            for (Link link : extra.links()) {
                if (link == null || link.platform() == null || link.url() == null || link.url().getHost() == null
                        || !"https".equals(link.url().getScheme()) || link.url().getRawUserInfo() != null)
                    throw new CommunityFailure(INVALID);
            }
        } else {
            Download download = extra.download();
            if (!extra.links().isEmpty() || download == null || !endpoint(card).equals(download.url())
                    || fields.getAsJsonObject("download").has("fileName"))
                throw new CommunityFailure(INVALID);
            CommunityPackage.validate(card, download);
        }
        return new Detail(card, extra.license(), extra.notes(), List.copyOf(extra.links()), extra.download());
    }

    Profile me(String token) {
        Profile profile = json(readJson(URI.create(resource + "/me"), token), Profile.class);
        if (profile.userId() == null || profile.username() == null) throw new CommunityFailure(INVALID);
        return profile;
    }

    private URI endpoint(Card card) {
        return URI.create(resource + "/resources/" + card.resourceId() + "/versions/" + card.latestVersionId() + "/download");
    }

    byte[] download(Detail detail, String token) {
        Card card = detail.card();
        if (card.kind() == Kind.PLUGIN) throw new CommunityFailure(INVALID);
        int limit = detail.download().size();
        var response = get(endpoint(card), token, limit);
        if (response.statusCode() == 302) {
            String location = response.headers().firstValue("Location").orElse("");
            URI signed;
            try {
                signed = URI.create(location);
            } catch (IllegalArgumentException invalid) {
                throw new CommunityFailure(INVALID);
            }
            if (card.kind() != Kind.SKILL || !sameOrigin(files, signed)) throw new CommunityFailure(INVALID);
            // 单独请求,无 Authorization、Cookie,不继续跟随跳转。
            response = get(signed, null, limit);
        }
        if (response.statusCode() != 200) throw new CommunityFailure(INVALID);
        if (card.kind() == Kind.PERSONA)
            checkAttachment(response.headers().allValues("Content-Disposition"), card.fileName());
        return response.body();
    }

    // v1 只发一个 UTF-8 filename*。按 RFC 8187 核对字节,“+”不是空格,响应头不参与选路径。
    private static final Pattern ATTACHMENT = Pattern.compile(
            "(?i)attachment[ \\t]*;[ \\t]*filename\\*[ \\t]*=[ \\t]*UTF-8''([a-z0-9!#$&+.^_|~%\\x60-]+)");

    static void checkAttachment(List<String> headers, String expected) {
        if (headers.size() != 1) throw new CommunityFailure(INVALID);
        var match = ATTACHMENT.matcher(headers.getFirst());
        if (!match.matches()) throw new CommunityFailure(INVALID);
        String value = match.group(1);
        var bytes = new ByteArrayOutputStream();
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (ch != '%') {
                bytes.write(ch);
                continue;
            }
            if (i + 2 >= value.length() || !HexFormat.isHexDigit(value.charAt(i + 1))
                    || !HexFormat.isHexDigit(value.charAt(i + 2))) throw new CommunityFailure(INVALID);
            bytes.write(HexFormat.fromHexDigits(value, i + 1, i + 3));
            i += 2;
        }
        if (!Arrays.equals(expected.getBytes(StandardCharsets.UTF_8), bytes.toByteArray()))
            throw new CommunityFailure(INVALID);
    }

    private static boolean sameOrigin(URI origin, URI target) {
        return origin.getScheme().equals(target.getScheme()) && origin.getHost().equalsIgnoreCase(target.getHost())
                && origin.getPort() == target.getPort() && target.getRawUserInfo() == null;
    }

    private static <T> T json(JsonObject fields, Class<T> type) {
        try {
            T value = JSON.fromJson(fields, type);
            if (value != null) return value;
        } catch (RuntimeException malformed) {
            throw new CommunityFailure(INVALID);
        }
        throw new CommunityFailure(INVALID);
    }

    private JsonObject readJson(URI uri, String token) {
        var response = get(uri, token, JSON_LIMIT);
        if (response.statusCode() != 200) throw new CommunityFailure(INVALID);
        try {
            var text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(response.body()));
            return JsonParser.parseString(text.toString()).getAsJsonObject();
        } catch (java.nio.charset.CharacterCodingException | RuntimeException malformed) {
            throw new CommunityFailure(INVALID);
        }
    }

    private HttpResponse<byte[]> get(URI uri, String token, int limit) {
        long wait = retryAt - System.currentTimeMillis();
        if (wait > 0) throw new CommunityFailure(LIMIT, Long.toString((wait + 999) / 1000));
        var request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(25));
        if (token != null) request.header("Authorization", "Bearer " + token);
        var future = HTTP.sendAsync(request.build(), info -> new LimitedBody(info.statusCode() == 200 ? limit : 65536));
        HttpResponse<byte[]> response;
        try {
            response = future.get(30, TimeUnit.SECONDS);
        } catch (Exception e) {
            future.cancel(true);
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            throw new CommunityFailure(e.getCause() instanceof CommunityFailure ? INVALID : OFFLINE);
        }
        int status = response.statusCode();
        if (status == 200 || status == 302) return response;
        if (status == 429) {
            long seconds = response.headers().firstValue("Retry-After").filter(s -> s.matches("[0-9]{1,9}"))
                    .map(Long::parseLong).orElse(60L);
            retryAt = System.currentTimeMillis() + seconds * 1000;
            throw new CommunityFailure(LIMIT, Long.toString(seconds));
        }
        String code = "";
        try {
            JsonObject body = JsonParser.parseString(new String(response.body(), StandardCharsets.UTF_8)).getAsJsonObject();
            code = body.getAsJsonObject("error").get("code").getAsString();
        } catch (RuntimeException malformed) {
            // 网关错误可能没有 API 错误对象,仍按 HTTP 状态处理。
        }
        throw new CommunityFailure(switch (status) {
            case 401 -> LOGIN;
            case 403 -> switch (code) {
                case "account_restricted" -> RESTRICTED;
                case "insufficient_scope" -> SCOPE;
                default -> UNAVAILABLE;
            };
            case 404 -> UNAVAILABLE;
            default -> status >= 500 ? OFFLINE : INVALID;
        });
    }

    /** 分块传输同样受限,不能等整份正文分配完才查长度。 */
    private static final class LimitedBody implements HttpResponse.BodySubscriber<byte[]> {
        private final HttpResponse.BodySubscriber<byte[]> body = HttpResponse.BodySubscribers.ofByteArray();
        private Flow.Subscription subscription;
        private long remaining;

        LimitedBody(int limit) { remaining = limit; }

        @Override public CompletionStage<byte[]> getBody() { return body.getBody(); }
        @Override public void onSubscribe(Flow.Subscription s) { subscription = s; body.onSubscribe(s); }
        @Override public void onError(Throwable t) { body.onError(t); }
        @Override public void onComplete() { body.onComplete(); }

        @Override public void onNext(List<ByteBuffer> buffers) {
            for (ByteBuffer buffer : buffers) {
                remaining -= buffer.remaining();
                if (remaining < 0) {
                    subscription.cancel();
                    body.onError(new CommunityFailure(INVALID));
                    return;
                }
            }
            body.onNext(buffers);
        }
    }
}
