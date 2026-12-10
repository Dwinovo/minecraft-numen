package com.dwinovo.numen.api.agent.llm;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;

/**
 * 图片引用在工具结果信封、对话记录的用户行与队列条目里的那一种写法:{@code [{"id":…,"media":…}]}。
 * 全仓只在这里写与读,字节永远不在这些地方。
 */
public final class PictureRefs {

    private PictureRefs() {}

    public static JsonArray write(List<PictureRef> refs) {
        JsonArray out = new JsonArray();
        for (PictureRef ref : refs) {
            JsonObject o = new JsonObject();
            o.addProperty("id", ref.id());
            o.addProperty("media", ref.mediaType());
            out.add(o);
        }
        return out;
    }

    /** 读一串引用;没有、不是数组、缺字段的跳过。 */
    public static List<PictureRef> read(JsonElement el) {
        if (el == null || !el.isJsonArray()) {
            return List.of();
        }
        List<PictureRef> out = new ArrayList<>();
        for (JsonElement each : el.getAsJsonArray()) {
            if (!each.isJsonObject()) {
                continue;
            }
            JsonObject o = each.getAsJsonObject();
            JsonElement id = o.get("id");
            JsonElement media = o.get("media");
            if (id == null || media == null || !id.isJsonPrimitive() || !media.isJsonPrimitive()) {
                continue;
            }
            out.add(new PictureRef(id.getAsString(), media.getAsString()));
        }
        return List.copyOf(out);
    }
}
