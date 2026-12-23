package com.dwinovo.numen.api.client.stt;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

/** 极简 multipart/form-data 构造:一个文件字段 {@code file},前面可以有一个文本字段 {@code model}。 */
final class Multipart {

    private Multipart() {}

    /** @param model 空串是没有这个字段 */
    static byte[] build(String boundary, String model, String filename, byte[] fileBytes) {
        String dash = "--" + boundary + "\r\n";
        StringBuilder head = new StringBuilder();
        if (!model.isEmpty()) {
            head.append(dash)
                    .append("Content-Disposition: form-data; name=\"model\"\r\n\r\n")
                    .append(model).append("\r\n");
        }
        head.append(dash)
                .append("Content-Disposition: form-data; name=\"file\"; filename=\"").append(filename).append("\"\r\n")
                .append("Content-Type: audio/wav\r\n\r\n");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(head.toString().getBytes(StandardCharsets.UTF_8));
        out.writeBytes(fileBytes);
        out.writeBytes(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        return out.toByteArray();
    }
}
