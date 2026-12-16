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
import java.util.Locale;
import java.util.Map;

/**
 * 收图:一张图进她的对话之前过的那道门,图是哪来的都一样。图要从主人的客户端传到服务端、存进世界的数据库、重进游戏时再取回来,
 * 进了对话之后每一轮还要再发给模型,所以门把每一张图收成一份"线内最好的质量"的图,只编码一次,之后各处用的都是这一份
 * (llm 0021)。
 *
 * <p>两条线:长边 {@link #MAX_EDGE}(1080p 的长边,各家模型接口里这个量级以内都不再缩)、单张 {@link #MAX_BYTES}。
 * 两种进法,编法是同一套:
 * <ul>
 *   <li>{@link #admit(Picture)}:交来的是编好的图。是 PNG、JPEG、GIF(各家协议都带得了)、又在两条线以内的原样放行,一个字节不动,
 *       媒体类型按解码器认出的格式写、不信交来的标签;别的读得出的格式(系统剪贴板给的 BMP、TIFF)与超了线的一样解开,走下面的编法;
 *       读不成图的不收。</li>
 *   <li>{@link #encode(BufferedImage)}:交来的是像素(拍照的一方不自己编码),直接走下面的编法。</li>
 * </ul>
 *
 * <h2>编法</h2>
 * <ol>
 *   <li>宽高按比例缩到 {@link #MAX_EDGE} 以内;</li>
 *   <li>质量依次取 {@link #QUALITIES}:每一档把 PNG 与这一档的 JPEG 取小的,第一份装得下的就是它;</li>
 *   <li>各档都装不下,宽高各乘 {@link #SHRINK},从最高的质量再来。</li>
 * </ol>
 * 缩了边长的,结果里带一句说给模型的话(原来多大、现在多大);只降质量不改大小的不说。
 *
 * <p>这两条线全仓库只在这里写一次:图最大拍多大、服务端的图片表一张至多存多大,读的都是这里;
 * 交来的图读进内存之前的上限({@link #MAX_INPUT_BYTES})也在这里。
 */
public final class PictureGate {

    /** 图的宽和高各至多这么多像素。 */
    public static final int MAX_EDGE = 1920;

    /** 一张图至多这么多字节:装得下默认范围的 Look 图与压过的 1080p 截图。 */
    public static final int MAX_BYTES = 512 * 1024;

    /**
     * 交来门口的一份图(选的文件、剪贴板上的)读进内存之前至多这么多字节:再大就不是聊天里发的图,不读。
     * 装得下 4K 截图在剪贴板上的位图(3840×2160×4 约 32 MB)。
     */
    public static final long MAX_INPUT_BYTES = 64L << 20;

    /** JPEG 质量,从高到低:方块贴图是硬边,压得狠了边上起毛,所以先试最好的。 */
    private static final float[] QUALITIES = {0.95f, 0.85f, 0.70f, 0.55f};
    /** 各档质量都装不下时,宽高各乘这么多再来。 */
    private static final double SHRINK = 0.75;

    /** 各家模型协议都带得了的格式:解码器报的格式名(小写)与它的媒体类型。别的读得出的格式要重新编码。 */
    private static final Map<String, String> CARRIED = Map.of("png", "image/png", "jpeg", "image/jpeg", "gif", "image/gif");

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
                String media = CARRIED.get(reader.getFormatName().toLowerCase(Locale.ROOT));
                if (media != null && reader.getWidth(0) <= maxEdge && reader.getHeight(0) <= maxEdge
                        && picture.data().length <= maxBytes) {
                    // 媒体类型按字节里实际的格式写,不信交来的标签;字节不动
                    return new Admission.Admitted(media.equals(picture.mediaType()) ? picture : new Picture(media, picture.data()), "");
                }
                image = reader.read(0);
            } finally {
                reader.dispose();
            }
        } catch (IOException | RuntimeException unreadable) {
            // 解码器对坏掉的图两种异常都抛;哪一种都是"这不是一张读得出来的图"。
            return new Admission.Refused("the picture could not be read as an image: " + unreadable.getMessage());
        }
        return encode(image, maxEdge, maxBytes);
    }

    /** 一张像素过门:按"编法"编成一张图。大图要几百毫秒,别在游戏线程上叫。 */
    public static Admission encode(BufferedImage pixels) {
        return encode(pixels, MAX_EDGE, MAX_BYTES);
    }

    /** {@link #encode(BufferedImage)} 的本体;两条线作参数,单测拿小的线走到每一步。 */
    static Admission encode(BufferedImage image, int maxEdge, int maxBytes) {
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
            boolean sameSize = width == originalWidth && height == originalHeight;
            Picture fitting = encoded(sameSize ? image : resized(image, width, height), maxBytes);
            if (fitting != null) {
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

    /** 这个大小的图按质量表的次序编:每一档取 PNG 与 JPEG 里小的,第一份装得下的;哪档都装不下是 null。PNG 与质量无关,只编一次。 */
    private static Picture encoded(BufferedImage sized, int maxBytes) {
        byte[] png = png(sized);
        BufferedImage opaque = opaque(sized);
        for (float quality : QUALITIES) {
            byte[] jpeg = jpeg(opaque, quality);
            if (Math.min(png.length, jpeg.length) <= maxBytes) {
                return jpeg.length < png.length ? new Picture("image/jpeg", jpeg) : new Picture("image/png", png);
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
