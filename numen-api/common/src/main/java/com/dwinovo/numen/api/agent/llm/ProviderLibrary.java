package com.dwinovo.numen.api.agent.llm;

import com.dwinovo.numen.api.agent.catalog.ThinkingLevel;
import com.dwinovo.numen.api.keys.Keys;
import com.dwinovo.numen.api.library.EntryId;
import com.dwinovo.numen.api.library.Library;
import com.dwinovo.numen.api.library.LibraryKind;
import com.dwinovo.numen.api.library.EntryName;
import com.google.gson.JsonObject;

import java.util.List;

/**
 * 主人的模型档案库:库的一种({@link #KIND}),一份档案一个 JSON 文件——{@code provider/<命名空间>/<名字>.json}。Numen 或插件随包带来的
 * 推荐配置与主人自己写的在同一个货架里,存储、开关、同步都是 {@link Library} 这一套;一位同伴选定其中一条,她的请求就跑在那条档案的后端上。
 *
 * <p>档案<b>不含 key</b>:只写用哪个服务商、哪个型号这些。key 按服务商存在钥匙串里({@link Keys}),
 * 所以一条内置档案填上对应服务商的 key 就能用,jar 里永远没有 key。没填 key 的档案在第一次请求时给出一条诚实的错误
 * ({@code Mind.unavailable}),不退到别的档案。
 *
 * <p>档案只存玩家填的东西({@link ConnectionProfile},选的思考档位也在里面);能力(上下文、能选哪几档思考、协议、缺省地址)一律经 {@link ModelCatalog}
 * 解析到型号目录里查,档案、界面、压缩阈值、请求都从那一个解析结果取。
 *
 * <p>线程:大脑的线程。
 */
public final class ProviderLibrary {

    /** 模型档案这种库:一条一个 {@code .json}。 */
    public static final LibraryKind KIND = LibraryKind.files("provider", ".json");

    /** 一份档案;{@code id} 是 {@code 命名空间:文件名},{@code name} 是给人看的名字(文件里的 {@code "name"})。可以不完整:没填 key 的档案在第一次请求时给出诚实的错误。 */
    public record Entry(String id, String name, ConnectionProfile profile) {}

    private final Library library;
    private final Keys keys;
    private final ModelCatalog catalog;

    public ProviderLibrary(Library library, Keys keys, ModelCatalog catalog) {
        this.library = library;
        this.keys = keys;
        this.catalog = catalog;
    }

    public ModelCatalog catalog() {
        return catalog;
    }

    /** 找 key 用的钥匙串。 */
    public Keys keys() {
        return keys;
    }

    /** 此刻在用的档案(没关掉的)。 */
    public List<Entry> list() {
        return library.active().stream().map(ProviderLibrary::entry).filter(java.util.Objects::nonNull).toList();
    }

    /** 叫这个 id、此刻在用的档案;没有或被关掉是 {@code null}。 */
    public Entry get(String id) {
        Library.Entry entry = library.find(EntryId.parse(id));
        return entry == null ? null : entry(entry);
    }

    /** 这份档案用的 key;档案不在或没填 key 是 {@code null}。 */
    public String key(String id) {
        Entry entry = get(id);
        return entry == null ? null : keys.find(entry.profile().provider());
    }

    /**
     * 把档案解析成发请求要的全部,原样,不兜底:没有这个 id → 缺地址缺 key 的端点,和没填完的档案一样给出诚实的错误。
     * 代理是逐档案的(国内外站点常需不同的走线);留空跟随全局设置。
     */
    public LlmEndpoint resolve(String id) {
        Entry entry = get(id);
        if (entry == null) {
            return catalog.unresolved();
        }
        return catalog.resolve(entry.profile().withApiKey(keys.find(entry.profile().provider())));
    }

    /** 新建档案:只有名字必填,其余可以空。id 由名字清洗而来,重名自动加 _2 后缀;名字写进文件。 */
    public Entry create(String name, ConnectionProfile profile) {
        EntryId id = library.shelf().unique(EntryId.MINE, EntryId.clean(name, "profile"));
        library.shelf().write(id, EntryName.with(KIND, id, null, write(profile), name));
        return entry(library.findAny(id));
    }

    /** 改档案的内容(同一个 id,名字不变);没有这一条是 {@code null}。 */
    public Entry update(String id, ConnectionProfile profile) {
        EntryId entry = EntryId.parse(id);
        Library.Entry now = entry == null ? null : library.findAny(entry);
        if (now == null) {
            return null;
        }
        library.shelf().write(entry, EntryName.with(KIND, entry, now.text(), write(profile), now.name()));
        return entry(library.findAny(entry));
    }

    /** 删档案。绑定跟着同伴走,这里不管。 */
    public void remove(String id) {
        EntryId entry = EntryId.parse(id);
        if (entry != null) {
            library.shelf().delete(entry);
        }
    }

    /** 一个文件读成档案;手写坏了的文件记一笔并当作没有,不连累别的档案。 */
    private static Entry entry(Library.Entry entry) {
        try {
            return new Entry(entry.id().toString(), entry.name(), read(entry.text()));
        } catch (RuntimeException unreadable) {
            com.dwinovo.numen.api.Constants.LOG.warn("[numen-providers] {} cannot be parsed, skipped: {}", entry.path(),
                    unreadable.toString());
            return null;
        }
    }

    // ---- 档案的 JSON(文件里的样子,也是经库协议传的样子):没有 key ----

    /** 档案文件的正文读成档案内容。 */
    public static ConnectionProfile read(String json) {
        return profileFromJson(com.google.gson.JsonParser.parseString(json).getAsJsonObject());
    }

    /** 档案内容写成文件的正文。 */
    public static String write(ConnectionProfile profile) {
        return profileToJson(profile).toString();
    }

    public static ConnectionProfile profileFromJson(JsonObject o) {
        return new ConnectionProfile(
                strOrNull(o, "provider"), strOrNull(o, "protocol"), strOrNull(o, "model"),
                null, strOrNull(o, "base_url"), strOrNull(o, "proxy"),
                ThinkingLevel.byId(strOrNull(o, "thinking")),
                o.has("ctx") && o.get("ctx").isJsonPrimitive() ? o.get("ctx").getAsInt() : 0,
                o.has("temperature") && o.get("temperature").isJsonPrimitive()
                        ? o.get("temperature").getAsDouble() : null,
                o.has("max_tokens") && o.get("max_tokens").isJsonPrimitive() ? o.get("max_tokens").getAsInt() : 0,
                o.has("compat") && o.get("compat").isJsonObject() ? o.getAsJsonObject("compat") : null,
                o.has("reserve_tokens") && o.get("reserve_tokens").isJsonPrimitive()
                        ? o.get("reserve_tokens").getAsInt() : 0,
                o.has("keep_recent_tokens") && o.get("keep_recent_tokens").isJsonPrimitive()
                        ? o.get("keep_recent_tokens").getAsInt() : 0,
                o.has("balance") && o.get("balance").isJsonObject()
                        ? o.getAsJsonObject("balance") : null);
    }

    /** {@link #profileFromJson} 的逆。 */
    public static JsonObject profileToJson(ConnectionProfile p) {
        JsonObject o = new JsonObject();
        if (nb(p.provider())) o.addProperty("provider", p.provider());
        if (nb(p.protocol())) o.addProperty("protocol", p.protocol());
        if (nb(p.model())) o.addProperty("model", p.model());
        if (nb(p.baseUrl())) o.addProperty("base_url", p.baseUrl());
        if (nb(p.proxy())) o.addProperty("proxy", p.proxy());
        if (p.thinking() != ThinkingLevel.AUTO) o.addProperty("thinking", p.thinking().id());
        if (p.ctx() > 0) o.addProperty("ctx", p.ctx());
        if (p.temperature() != null) o.addProperty("temperature", p.temperature());
        if (p.maxTokens() > 0) o.addProperty("max_tokens", p.maxTokens());
        if (p.compat() != null && p.compat().size() > 0) o.add("compat", p.compat());
        if (p.reserveTokens() > 0) o.addProperty("reserve_tokens", p.reserveTokens());
        if (p.keepRecentTokens() > 0) o.addProperty("keep_recent_tokens", p.keepRecentTokens());
        if (p.balance() != null && p.balance().size() > 0) o.add("balance", p.balance());
        return o;
    }

    private static String strOrNull(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : null;
    }

    private static boolean nb(String s) {
        return s != null && !s.isBlank();
    }
}
