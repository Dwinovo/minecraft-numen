package com.dwinovo.numen.api.agent.provider;

import com.google.gson.JsonObject;

import java.util.Base64;

/**
 * 三种协议里一张图的块。工具结果与主人的话共用这一处,形状只写一次。
 */
final class WireImages {

    private WireImages() {}

    /** Chat Completions:{@code {"type":"image_url","image_url":{"url":dataURL}}}。 */
    static JsonObject chat(Picture picture) {
        JsonObject url = new JsonObject();
        url.addProperty("url", picture.dataUrl());
        JsonObject image = new JsonObject();
        image.addProperty("type", "image_url");
        image.add("image_url", url);
        return image;
    }

    /** Responses:{@code {"type":"input_image","detail":"auto","image_url":dataURL}}。 */
    static JsonObject responses(Picture picture) {
        JsonObject image = new JsonObject();
        image.addProperty("type", "input_image");
        image.addProperty("detail", "auto");
        image.addProperty("image_url", picture.dataUrl());
        return image;
    }

    /** Anthropic:{@code {"type":"image","source":{"type":"base64","media_type":…,"data":…}}}。 */
    static JsonObject anthropic(Picture picture) {
        JsonObject source = new JsonObject();
        source.addProperty("type", "base64");
        source.addProperty("media_type", picture.mediaType());
        source.addProperty("data", Base64.getEncoder().encodeToString(picture.data()));
        JsonObject image = new JsonObject();
        image.addProperty("type", "image");
        image.add("source", source);
        return image;
    }
}
