package com.dwinovo.numen.api.agent.llm;

import com.dwinovo.numen.api.agent.provider.Picture;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Iterator;

/**
 * 收图:一张图进她的对话之前过的那道门,图是哪来的都一样。两条线({@link #MAX_EDGE}、{@link #MAX_BYTES})以内的原样放行,
 * 一个字节不动;超了的缩到线内再放行;读不成图的不收。
 *
 * <p>为什么要有这道门:模型接口对图的边长与单张的字节数有硬线,超了整个请求被拒;图进了对话之后每一轮都要再发,
 * 所以一张超线的图会让之后每一轮都发不出去。两条线与缩法都与 pi 的 {@code processImage} 相同。
 *
 * <h2>超了怎么缩</h2>
 * <ol>
 *   <li>宽高按比例缩到 {@link #MAX_EDGE} 以内;</li>
 *   <li>编成 PNG 与质量 80 的 JPEG,取小的那份,装得下就是它;</li>
 *   <li>装不下,JPEG 的质量依次降到 70、55、40;</li>
 *   <li>还装不下,宽高各乘 0.75,从第 2 步再来。</li>
 * </ol>
 *
 * <p>这两条线全仓库只在这里写一次:图最大拍多大、服务端的图片表一张至多存多大,读的都是这里。
 */
public final class PictureGate {

    /** 图的宽和高各至多这么多像素:各家模型接口里最紧的那条。 */
    public static final int MAX_EDGE = 2000;

    /** 一张图编成 base64 要短于这么多字符:4.5 MiB,在各家里最紧的单张 5 MB 之下留了余量。 */
    private static final int BASE64_BELOW = 9 << 19;

    /** 一张图至多这么多字节:再多一个,它的 base64 就到了 {@link #BASE64_BELOW}。 */
    public static final int MAX_BYTES = (BASE64_BELOW / 4 - 1) * 3;

    /** 缩过的图先用这个质量编 JPEG。 */
    private static final float JPEG_QUALITY = 0.80f;
    /** 装不下时 JPEG 依次再试的质量。 */
    private static final float[] LOWER_JPEG_QUALITIES = {0.70f, 0.55f, 0.40f};
    /** 各档质量都装不下时,宽高各乘这么多再来。 */
    private static final double SHRINK = 0.75;

    private PictureGate() {}

    /** 这道门的答复。 */
    public sealed interface Admission {

        /**
         * 放行。
         *
         * @param picture 进对话的那一张;没动过的就是交来的那个对象
         * @param note    缩过大小的,说给模型的一句(原来多大、现在多大);大小没变是空串
         */
        record Admitted(Picture picture, String note) implements Admission {}

        /** 不收;{@code why} 是说给模型的原因。 */
        record Refused(String why) implements Admission {}
    }

    /** 一张图过门。超线的图要解码再编码,大图要几百毫秒,别在游戏线程上叫。 */
    public static Admission admit(Picture picture) {
        return admit(picture, MAX_EDGE, MAX_BYTES);
    }

    /** {@link #admit(Picture)} 的本体;两条线作参数,单测拿小的线走到每一步。 */
    static Admission admit(Picture picture, int maxEdge, int maxBytes) {
        BufferedImage image;
        try (ImageInputStream in = new MemoryCacheImageInputStream(new ByteArrayInputStream(picture.data()))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) {
                return new Admission.Refused("the picture is not in an image format that can be read");
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(in, true, true);
                if (reader.getWidth(0) <= maxEdge && reader.getHeight(0) <= maxEdge && picture.data().length <= maxBytes) {
                    return new Admission.Admitted(picture, "");
                }
                image = reader.read(0);
            } finally {
                reader.dispose();
            }
        } catch (IOException | RuntimeException unreadable) {
            // 解码器对坏掉的图两种异常都抛;哪一种都是"这不是一张读得出来的图"。
            return new Admission.Refused("the picture could not be read as an image: " + unreadable.getMessage());
        }
        return shrunk(image, maxEdge, maxBytes);
    }

    private static Admission shrunk(BufferedImage image, int maxEdge, int maxBytes) {
        int originalWidth = image.getWidth();
        int originalHeight = image.getHeight();
        int width = originalWidth;
        int height = originalHeight;
        if (width > maxEdge) {
            height = scaled(height, maxEdge, width);
            width = maxEdge;
        }
        if (height > maxEdge) {
            width = scaled(width, maxEdge, height);
            height = maxEdge;
        }
        while (true) {
            Picture fitting = encoded(resized(image, width, height), maxBytes);
            if (fitting != null) {
                boolean sameSize = width == originalWidth && height == originalHeight;
                return new Admission.Admitted(fitting, sameSize ? ""
                        : "[Picture: original " + originalWidth + "x" + originalHeight + ", shown at " + width + "x" + height + ".]");
            }
            if (width == 1 && height == 1) {
                return new Admission.Refused("the picture could not be made small enough to send");
            }
            width = Math.max(1, (int) (width * SHRINK));
            height = Math.max(1, (int) (height * SHRINK));
        }
    }

    /** {@code length} 按 {@code to / from} 的比例缩,至少 1。 */
    private static int scaled(int length, int to, int from) {
        return (int) Math.max(1, Math.round((double) length * to / from));
    }

    /** 这个大小的图按上面的次序编出来、第一份装得下的;哪份都装不下是 null。 */
    private static Picture encoded(BufferedImage sized, int maxBytes) {
        byte[] png = png(sized);
        BufferedImage opaque = opaque(sized);
        byte[] jpeg = jpeg(opaque, JPEG_QUALITY);
        if (Math.min(png.length, jpeg.length) <= maxBytes) {
            return jpeg.length < png.length ? new Picture("image/jpeg", jpeg) : new Picture("image/png", png);
        }
        for (float quality : LOWER_JPEG_QUALITIES) {
            byte[] lower = jpeg(opaque, quality);
            if (lower.length <= maxBytes) {
                return new Picture("image/jpeg", lower);
            }
        }
        return null;
    }

    /** 缩到指定大小的一份。一次至多缩一半:一步缩太多,双线性只取得到邻近几个像素,细线会断。 */
    private static BufferedImage resized(BufferedImage source, int width, int height) {
        int type = source.getColorModel().hasAlpha() ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB;
        BufferedImage current = source;
        do {
            int stepWidth = Math.max(width, current.getWidth() / 2);
            int stepHeight = Math.max(height, current.getHeight() / 2);
            BufferedImage next = new BufferedImage(stepWidth, stepHeight, type);
            Graphics2D graphics = next.createGraphics();
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            graphics.drawImage(current, 0, 0, stepWidth, stepHeight, null);
            graphics.dispose();
            current = next;
        } while (current.getWidth() != width || current.getHeight() != height);
        return current;
    }

    /** JPEG 没有透明:带透明的图铺在白底上,不带的就是它自己。 */
    private static BufferedImage opaque(BufferedImage image) {
        if (!image.getColorModel().hasAlpha()) {
            return image;
        }
        BufferedImage flat = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = flat.createGraphics();
        graphics.drawImage(image, 0, 0, Color.WHITE, null);
        graphics.dispose();
        return flat;
    }

    private static byte[] png(BufferedImage image) {
        return written("png", image, null);
    }

    private static byte[] jpeg(BufferedImage image, float quality) {
        return written("jpeg", image, quality);
    }

    /** {@code quality} 是 null 就按这个格式的默认写法。 */
    private static byte[] written(String format, BufferedImage image, Float quality) {
        ImageWriter writer = ImageIO.getImageWritersByFormatName(format).next();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ImageOutputStream out = new MemoryCacheImageOutputStream(bytes)) {
            writer.setOutput(out);
            ImageWriteParam param = writer.getDefaultWriteParam();
            if (quality != null) {
                param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                param.setCompressionQuality(quality);
            }
            writer.write(null, new IIOImage(image, null, null), param);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            writer.dispose();
        }
        return bytes.toByteArray();
    }
}
