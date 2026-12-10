package com.dwinovo.numen.api.client.picture;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.agent.provider.Picture;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * 对话里与输入行上的图:字节解成缩略图(或放大用的大图),注册成纹理,按编号缓存。
 * 解码与缩放都在后台线程,注册纹理在主线程;没解好、解不开的这一刻是 {@code null},下一帧再看。
 *
 * <p>注意 {@link NativeImage#read(byte[])} 只认 PNG(内部控制台会校验 PNG 头),而对话里的图可能是 JPEG,
 * 所以这里统一用 {@link ImageIO} 解码,再按 {@code VectorTextures} 的办法逐像素拷进 {@link NativeImage}。
 */
public final class PictureTextures {

    /** 输入行与气泡里缩略图的边长。 */
    public static final int THUMB_SIZE = 96;
    /** 放大视图里图的最大边。 */
    public static final int FULL_EDGE = 1000;
    /** 纹理缓存的上限:一张缩略图约 36 KB,到顶就整批放掉,下一帧按需重建。 */
    private static final int CACHE_LIMIT = 128;

    public record Loaded(ResourceLocation texture, int width, int height) {}

    private static final Map<String, Loaded> CACHE = new HashMap<>();
    private static final Set<String> PENDING = new HashSet<>();
    private static final Set<String> FAILED = new HashSet<>();

    private PictureTextures() {}

    /** 缩略图:方块、cover 裁切;没准备好是 {@code null}。 */
    public static Loaded thumbnail(String key, Picture picture) {
        return load("t:" + key, picture, THUMB_SIZE, THUMB_SIZE, true);
    }

    /** 放大看:按原比例缩到 {@link #FULL_EDGE} 以内;没准备好是 {@code null}。 */
    public static Loaded full(String key, Picture picture) {
        return load("f:" + key, picture, FULL_EDGE, FULL_EDGE, false);
    }

    /** 这张图已经解过且失败:别再等它。 */
    public static boolean failed(String key) {
        return FAILED.contains("t:" + key);
    }

    private static Loaded load(String cacheKey, Picture picture, int maxW, int maxH, boolean cover) {
        Loaded ready = CACHE.get(cacheKey);
        if (ready != null || FAILED.contains(cacheKey) || !PENDING.add(cacheKey)) {
            return ready;
        }
        CompletableFuture.runAsync(() -> {
            BufferedImage source = decode(picture);
            if (source == null) {
                FAILED.add(cacheKey);
                PENDING.remove(cacheKey);
                Constants.LOG.warn("[numen-picture] could not decode a picture for the screen");
                return;
            }
            BufferedImage scaled = cover ? cover(source, maxW) : fit(source, maxW, maxH);
            NativeImage nativeImage = toNative(scaled);
            Minecraft.getInstance().execute(() -> {
                try {
                    ResourceLocation texture = ResourceLocation.fromNamespaceAndPath("numen",
                            "picture/" + cacheKey.replaceAll("[^a-zA-Z0-9_-]", "_"));
                    Minecraft.getInstance().getTextureManager().register(texture, new DynamicTexture(texture::toString, nativeImage));
                    if (CACHE.size() >= CACHE_LIMIT) {
                        releaseAll();
                    }
                    CACHE.put(cacheKey, new Loaded(texture, scaled.getWidth(), scaled.getHeight()));
                } finally {
                    PENDING.remove(cacheKey);
                }
            });
        });
        return null;
    }

    private static BufferedImage decode(Picture picture) {
        try {
            return ImageIO.read(new ByteArrayInputStream(picture.data()));
        } catch (Exception unreadable) {
            return null;
        }
    }

    /** 正方形缩略图:按短边放大到盖满,居中裁切。 */
    private static BufferedImage cover(BufferedImage source, int side) {
        BufferedImage out = new BufferedImage(side, side, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            double scale = Math.max(side / (double) source.getWidth(), side / (double) source.getHeight());
            int w = (int) Math.round(source.getWidth() * scale);
            int h = (int) Math.round(source.getHeight() * scale);
            g.drawImage(source, (side - w) / 2, (side - h) / 2, w, h, null);
        } finally {
            g.dispose();
        }
        return out;
    }

    /** 保持比例缩进 {@code maxW × maxH}。 */
    private static BufferedImage fit(BufferedImage source, int maxW, int maxH) {
        double scale = Math.min(1.0, Math.min(maxW / (double) source.getWidth(), maxH / (double) source.getHeight()));
        int w = Math.max(1, (int) Math.round(source.getWidth() * scale));
        int h = Math.max(1, (int) Math.round(source.getHeight() * scale));
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(source, 0, 0, w, h, null);
        } finally {
            g.dispose();
        }
        return out;
    }

    /** {@code VectorTextures} 的拷法:NativeImage 的 RGBA 像素按 ABGR 打包。 */
    private static NativeImage toNative(BufferedImage image) {
        NativeImage out = new NativeImage(NativeImage.Format.RGBA, image.getWidth(), image.getHeight(), false);
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int p = image.getRGB(x, y);
                out.setPixel(x, y, (p & 0xFF00FF00) | ((p >> 16) & 0xFF) | ((p & 0xFF) << 16));
            }
        }
        return out;
    }

    private static void releaseAll() {
        for (Loaded loaded : CACHE.values()) {
            Minecraft.getInstance().getTextureManager().release(loaded.texture());
        }
        CACHE.clear();
    }

    /** 断开连接或换世界时把纹理放掉。 */
    public static void clear() {
        if (Minecraft.getInstance().getTextureManager() == null) {
            CACHE.clear();
            return;
        }
        releaseAll();
        PENDING.clear();
        FAILED.clear();
    }
}
