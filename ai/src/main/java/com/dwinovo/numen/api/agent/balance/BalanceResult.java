package com.dwinovo.numen.api.agent.balance;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;

/**
 * 一次余额查询的结局。{@code state} 是给界面看的粗粒度状态，{@code error} 是厂家原话或传输失败的原因
 * （英文，给玩家看的标题由界面按 state 翻译）。{@code skipped} 是回包里读不出金额而略过的条目数（部分成功）。
 */
public record BalanceResult(String state, List<BalanceRow> rows, String error, int skipped) {

    public static final String OK = "ok";
    public static final String FAILED = "failed";
    /** 档案没填 key。 */
    public static final String NEED_KEY = "need_key";
    /** 档案解析不出地址。 */
    public static final String NEED_URL = "need_url";
    /** 没有预设，玩家也没自定义。 */
    public static final String NO_PRESET = "no_preset";
    /** 401/403：key 无效或没权限。 */
    public static final String AUTH = "auth";
    /** 档案没开启余额查询。 */
    public static final String OFF = "off";

    public BalanceResult {
        rows = rows == null ? List.of() : List.copyOf(rows);
        skipped = Math.max(0, skipped);
    }

    public BalanceResult(String state, List<BalanceRow> rows, String error) {
        this(state, rows, error, 0);
    }

    public static BalanceResult of(String state) {
        return new BalanceResult(state, List.of(), null);
    }

    public static BalanceResult failed(String error) {
        return new BalanceResult(FAILED, List.of(), error);
    }

    public static BalanceResult auth(String error) {
        return new BalanceResult(AUTH, List.of(), error);
    }

    public static BalanceResult ok(List<BalanceRow> rows) {
        return new BalanceResult(OK, rows, null, 0);
    }

    public static BalanceResult ok(List<BalanceRow> rows, int skipped) {
        return new BalanceResult(OK, rows, null, skipped);
    }

    public JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("state", state);
        if (!rows.isEmpty()) {
            JsonArray array = new JsonArray();
            for (BalanceRow row : rows) {
                array.add(row.toJson());
            }
            o.add("rows", array);
        }
        if (error != null && !error.isBlank()) {
            o.addProperty("error", error);
        }
        if (skipped > 0) {
            o.addProperty("skipped", skipped);
        }
        return o;
    }

    public static BalanceResult fromJson(JsonObject o) {
        String state = o.has("state") && o.get("state").isJsonPrimitive()
                ? o.get("state").getAsString() : FAILED;
        List<BalanceRow> rows = new ArrayList<>();
        if (o.has("rows") && o.get("rows").isJsonArray()) {
            for (JsonElement e : o.getAsJsonArray("rows")) {
                if (e.isJsonObject()) {
                    rows.add(BalanceRow.fromJson(e.getAsJsonObject()));
                }
            }
        }
        String error = o.has("error") && o.get("error").isJsonPrimitive()
                ? o.get("error").getAsString() : null;
        int skipped = 0;
        if (o.has("skipped") && o.get("skipped").isJsonPrimitive()) {
            try {
                skipped = Math.max(0, o.get("skipped").getAsInt());
            } catch (RuntimeException notANumber) {
                skipped = 0;
            }
        }
        return new BalanceResult(state, rows, error, skipped);
    }

    public boolean ok() {
        return OK.equals(state);
    }
}
