package com.dwinovo.numen.api.library;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * 一份内容的指纹:SHA-256 的前 12 位十六进制。"这份内容变了没有"问的都是它(座位目录的版本号、旧库布局里"这份文件被动过没有")。
 * 48 位对几百份内容,偶然撞上的概率可以忽略,所以不另造更长的。
 */
public final class Fingerprint {

    private Fingerprint() {}

    public static String of(byte[] bytes) {
        return sha256(bytes).substring(0, 12);
    }

    /** 和发布方的交付清单核对用完整摘要。 */
    public static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public static String of(String text) {
        return of(text.getBytes(StandardCharsets.UTF_8));
    }
}
