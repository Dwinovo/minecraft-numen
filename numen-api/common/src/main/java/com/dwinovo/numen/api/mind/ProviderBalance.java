package com.dwinovo.numen.api.mind;

import com.dwinovo.numen.api.agent.balance.BalancePresets;
import com.dwinovo.numen.api.agent.balance.BalanceQuery;
import com.dwinovo.numen.api.agent.balance.BalanceResult;
import com.dwinovo.numen.api.agent.balance.BalanceSpec;
import com.dwinovo.numen.api.agent.llm.ConnectionProfile;
import com.dwinovo.numen.api.agent.llm.LlmEndpoint;
import com.dwinovo.numen.api.agent.llm.ModelCatalog;
import com.dwinovo.numen.api.agent.llm.ProviderLibrary;
import com.dwinovo.numen.api.keys.Keys;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * 档案余额查询在本机的那一半：按档案取 key、解析端点、找预设，再交给 {@link BalanceQuery}。
 * 与 {@link ProviderForm} 一样只做解析与调度，网络在 {@code ai} 的机器里。
 *
 * <p>列表查询只查开启了余额查询的档案；表单里的"测试"不看开关，手头这份草稿先试再说。
 */
final class ProviderBalance {

    private ProviderBalance() {}

    /** 一次列表查询：body 里的 {@code ids}；没有就查全部在用的档案。每行带档案 id。 */
    static CompletableFuture<JsonArray> queryAll(ProviderLibrary providers, ModelCatalog catalog, JsonObject body) {
        try {
            List<String> ids = new ArrayList<>();
            if (body.has("ids") && body.get("ids").isJsonArray()) {
                for (JsonElement e : body.getAsJsonArray("ids")) {
                    if (e.isJsonPrimitive()) {
                        ids.add(e.getAsString());
                    }
                }
            }
            if (ids.isEmpty()) {
                providers.list().forEach(entry -> ids.add(entry.id()));
            }
            List<CompletableFuture<JsonObject>> rows = new ArrayList<>();
            for (String id : ids) {
                rows.add(queryProfile(providers, catalog, id));
            }
            return CompletableFuture.allOf(rows.toArray(new CompletableFuture[0]))
                    .thenApply(ignored -> {
                        JsonArray out = new JsonArray();
                        rows.forEach(row -> out.add(row.join()));
                        return out;
                    });
        } catch (RuntimeException error) {
            return CompletableFuture.failedFuture(error);
        }
    }

    /** 表单里的测试：用草稿里的 key（正在输入的），或钥匙串里这个服务商的；开关不看。 */
    static CompletableFuture<JsonObject> test(ModelCatalog catalog, Keys keys, JsonObject body) {
        try {
            ConnectionProfile profile = ProviderLibrary.profileFromJson(body.getAsJsonObject("draft"));
            String typed = body.has("key") && body.get("key").isJsonPrimitive()
                    ? body.get("key").getAsString() : "";
            String stored = keys.find(profile.provider());
            String key = !typed.isBlank() ? typed : stored == null ? "" : stored;
            LlmEndpoint endpoint = catalog.resolve(profile.withApiKey(key));
            BalanceSpec spec = BalanceSpec.effective(BalancePresets.hostOf(endpoint.baseUrl()),
                    endpoint.baseUrl(), profile.balance());
            CompletableFuture<BalanceResult> result;
            if (key.isBlank()) {
                result = CompletableFuture.completedFuture(BalanceResult.of(BalanceResult.NEED_KEY));
            } else if (spec == null) {
                result = CompletableFuture.completedFuture(BalanceResult.of(BalanceResult.NO_PRESET));
            } else {
                result = BalanceQuery.query(spec, key, endpoint.baseUrl(), endpoint.proxy(),
                        profile.provider(), profile.model());
            }
            return result.handle((r, error) -> row("", error == null ? r : failed(error)));
        } catch (RuntimeException error) {
            return CompletableFuture.completedFuture(row("", failed(error)));
        }
    }

    private static CompletableFuture<JsonObject> queryProfile(ProviderLibrary providers, ModelCatalog catalog, String id) {
        try {
            ProviderLibrary.Entry entry = providers.get(id);
            if (entry == null) {
                return CompletableFuture.completedFuture(row(id, BalanceResult.of(BalanceResult.OFF)));
            }
            ConnectionProfile profile = entry.profile();
            String key = providers.key(id);
            CompletableFuture<BalanceResult> result;
            if (key == null || key.isBlank()) {
                result = CompletableFuture.completedFuture(BalanceResult.of(BalanceResult.NEED_KEY));
            } else {
                LlmEndpoint endpoint = catalog.resolve(profile.withApiKey(key));
                BalanceSpec spec = BalanceSpec.effective(BalancePresets.hostOf(endpoint.baseUrl()),
                        endpoint.baseUrl(), profile.balance());
                if (spec == null) {
                    result = CompletableFuture.completedFuture(BalanceResult.of(BalanceResult.NO_PRESET));
                } else if (!spec.enabled()) {
                    result = CompletableFuture.completedFuture(BalanceResult.of(BalanceResult.OFF));
                } else {
                    result = BalanceQuery.query(spec, key, endpoint.baseUrl(), endpoint.proxy(),
                            profile.provider(), profile.model());
                }
            }
            return result.handle((r, error) -> row(id, error == null ? r : failed(error)));
        } catch (RuntimeException error) {
            return CompletableFuture.completedFuture(row(id, failed(error)));
        }
    }

    private static JsonObject row(String id, BalanceResult result) {
        JsonObject row = result.toJson();
        if (id != null && !id.isBlank()) {
            row.addProperty("id", id);
        }
        return row;
    }

    private static BalanceResult failed(Throwable error) {
        if (error == null) {
            return BalanceResult.failed("unknown error");
        }
        String said = error.getMessage();
        return BalanceResult.failed(said == null || said.isBlank()
                ? error.getClass().getSimpleName() : said);
    }
}
