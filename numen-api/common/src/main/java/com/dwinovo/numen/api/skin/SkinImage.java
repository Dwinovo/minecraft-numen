package com.dwinovo.numen.api.skin;

/**
 * 皮肤图:一张 png 能不能当皮肤用({@link #check})。不合格抛 {@link SkinError#BAD_IMAGE}。
 */
public final class SkinImage {

    /** 一张图最大多少字节:64×64 的 png 远小于此。 */
    public static final int MAX_BYTES = 256 * 1024;

    private static final byte[] PNG_MAGIC = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};

    private SkinImage() {}

    /** 是不是 64×64(或旧版 64×32)的 png,且不超过 {@link #MAX_BYTES}。 */
    public static void check(byte[] png) {
        if (png == null || png.length > MAX_BYTES) {
            throw SkinError.of(SkinError.BAD_IMAGE, "the image is bigger than " + MAX_BYTES / 1024 + " KiB");
        }
        if (png.length < 24 || !startsWith(png, PNG_MAGIC) || png[12] != 'I' || png[13] != 'H' || png[14] != 'D'
                || png[15] != 'R') {
            throw SkinError.of(SkinError.BAD_IMAGE, "it is not a png");
        }
        int width = intAt(png, 16);
        int height = intAt(png, 20);
        if (width != 64 || height != 64 && height != 32) {
            throw SkinError.of(SkinError.BAD_IMAGE, "a skin is 64x64 (or legacy 64x32), this one is "
                    + width + "x" + height);
        }
    }

    private static boolean startsWith(byte[] bytes, byte[] prefix) {
        for (int i = 0; i < prefix.length; i++) {
            if (bytes[i] != prefix[i]) {
                return false;
            }
        }
        return true;
    }

    private static int intAt(byte[] bytes, int at) {
        return (bytes[at] & 0xFF) << 24 | (bytes[at + 1] & 0xFF) << 16 | (bytes[at + 2] & 0xFF) << 8 | bytes[at + 3] & 0xFF;
    }
}
