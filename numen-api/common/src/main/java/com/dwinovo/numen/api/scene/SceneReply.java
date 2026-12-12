package com.dwinovo.numen.api.scene;

import com.dwinovo.numen.api.network.Wire;
import com.google.gson.JsonObject;

/**
 * 座位上一次场景请求的答复,二选一:{@link Delivered} 是编码好的场景({@code Scene.encode}),{@link Refused} 是写给她读的一句英文,
 * 说为什么拍不了、接下来能怎么办。两头读写 JSON 都只在这里。
 */
public sealed interface SceneReply {

    /** 一份场景能占的字符数:座位上一条消息至多 {@link Wire#MESSAGE_BYTES} 字节,留下答复本身的外壳;base64 的字符都是一个字节。 */
    int MAX_CHARS = Wire.MESSAGE_BYTES - 1024;

    /** 编码好的场景。 */
    record Delivered(String scene) implements SceneReply {}

    /** 拍不了,为什么。 */
    record Refused(String why) implements SceneReply {}

    /** 编码好的场景装得进一条消息就是它,装不下答拒绝,说明多大。 */
    static SceneReply fitting(String encoded) {
        return encoded.length() <= MAX_CHARS ? new Delivered(encoded)
                : new Refused("the scene is too big to send (" + encoded.length() + " characters, at most "
                        + MAX_CHARS + "): ask for a smaller range");
    }

    default JsonObject toJson() {
        JsonObject json = new JsonObject();
        if (this instanceof Delivered delivered) {
            json.addProperty("scene", delivered.scene());
        } else if (this instanceof Refused refused) {
            json.addProperty("refused", refused.why());
        }
        return json;
    }

    static SceneReply fromJson(JsonObject json) {
        return json.has("refused") ? new Refused(json.get("refused").getAsString())
                : new Delivered(json.get("scene").getAsString());
    }
}
