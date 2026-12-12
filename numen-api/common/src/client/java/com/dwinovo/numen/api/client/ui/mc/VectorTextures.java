package com.dwinovo.numen.api.client.ui.mc;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.agent.catalog.ProviderLogos;
import com.dwinovo.numen.api.client.ui.svg.RingRaster;
import com.dwinovo.numen.api.client.ui.svg.RoundRectRaster;
import com.dwinovo.numen.api.client.ui.svg.SvgIcon;
import com.dwinovo.numen.api.client.ui.svg.SvgRaster;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.Identifier;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 矢量图标、圆角矩形与圆环的贴图仓:图标(SVG)、九宫格与圆环上的一段按<b>实际物理像素</b>烘成白色透明度图,着色在画的时候做。
 * 缓存按 (图标, 物理边长)、(半径, 描边宽)、(内外半径, 张角) 取,缩放一变({@link #unit})旧尺寸的贴图整批释放、按新尺寸再烘;
 * 动态贴图不随资源重载走,所以缓存只在缩放变了或超了上限时整批释放。仅客户端渲染线程使用。
 *
 * <p>图标名是资源目录 {@code assets/numen/icons/<名>.svg} 里的文件名;{@code provider/<厂家 id>}
 * 取随包的 models.dev 标志({@link ProviderLogos})。
 */
public final class VectorTextures {

    /** 一张烘好的贴图:{@code side} 是边长(像素)。 */
    public record Baked(Identifier texture, int side) {}

    /** 上限:动画里出现的尺寸种类有限,超过说明在泄漏,整批清空重来。 */
    private static final int MAX_ENTRIES = 768;
    private static final String PROVIDER_PREFIX = "provider/";

    private static final Map<String, SvgIcon> ICONS = new HashMap<>();
    private static final Map<String, Baked> BAKED = new HashMap<>();
    /** 贴图是按哪两个缩放烘的:游戏的界面尺寸,与 Numen 自己的缩放(0 = 还没进过)。 */
    private static float gameUnit, numenUnit;
    /** Numen 自己的缩放此刻设下的值;0 = 不在其中。 */
    private static float scoped;
    private static int serial;

    private VectorTextures() {}

    /**
     * 此刻一个绘制单位占多少物理像素:Numen 自己的缩放({@link #scope})里是它,别处是游戏的界面尺寸。一帧里两种会交替着来
     * (世界上的轮盘按游戏的画、快捷输入按 Numen 的画),贴图按像素数存,两种缩放的各用各的;哪一种的值变了(改了界面尺寸、
     * 拉了窗口),按旧尺寸烘的贴图全部释放,按新尺寸再烘。
     */
    public static float unit() {
        float game = (float) Minecraft.getInstance().getWindow().getGuiScale();
        float numen = scoped != 0f ? scoped : numenUnit;
        if (game != gameUnit || numen != numenUnit) {
            gameUnit = game;
            numenUnit = numen;
            releaseAll();
        }
        return scoped != 0f ? scoped : game;
    }

    /** 进入按 {@code pxPerUnit} 缩放的屏幕:之后画的一个单位占这么多物理像素,直到 {@link #unscope}。 */
    public static void scope(float pxPerUnit) {
        scoped = pxPerUnit;
    }

    public static void unscope() {
        scoped = 0f;
    }

    /** 这个图标有没有文件(厂家标志按 models.dev 有没有给)。 */
    public static boolean has(String icon) {
        if (icon.startsWith(PROVIDER_PREFIX)) return ProviderLogos.of(icon.substring(PROVIDER_PREFIX.length())) != null;
        return Minecraft.getInstance().getResourceManager().getResource(location(icon)).isPresent();
    }

    /** 图标 {@code name} 在 {@code px × px} 物理像素下的贴图。文件缺失是代码里的笔误,抛出来。 */
    public static Baked icon(String name, int px) {
        return bake("i:" + name + ":" + px, () -> {
            int[] argb = SvgRaster.rasterize(svg(name), px);
            return new Raster(argb, px, px);
        });
    }

    /** 半径 {@code radius}、描边宽 {@code stroke}(0 = 实心)的圆角九宫格,单位都是物理像素。 */
    public static Baked slice(int radius, int stroke) {
        return bake("r:" + radius + ":" + stroke, () -> {
            int side = RoundRectRaster.side(radius);
            return new Raster(RoundRectRaster.bake(radius, stroke), side, side);
        });
    }

    /** 半径 {@code radius}(物理像素)的圆角九宫格的反面:圆角以外是实的。布局同 {@link #slice}。 */
    public static Baked cutout(int radius) {
        return bake("c:" + radius, () -> {
            int side = RoundRectRaster.side(radius);
            return new Raster(RoundRectRaster.bakeCutout(radius), side, side);
        });
    }

    /**
     * 圆环上的一段:内外半径 {@code inner}、{@code outer}(物理像素),从正右方起顺时针张 {@code sweepTenths} 个十分之一度
     * (3600 及以上是整圈)。布局见 {@link RingRaster}。
     */
    public static Baked ring(int inner, int outer, int sweepTenths) {
        return bake("g:" + inner + ":" + outer + ":" + sweepTenths, () -> {
            int side = RingRaster.side(outer);
            return new Raster(RingRaster.bake(inner, outer, sweepTenths / 10f), side, side);
        });
    }

    private record Raster(int[] argb, int w, int h) {}

    private interface Baker {
        Raster bake();
    }

    private static Baked bake(String key, Baker baker) {
        TextureManager tm = Minecraft.getInstance().getTextureManager();
        Baked cached = BAKED.get(key);
        if (cached != null) return cached;
        if (BAKED.size() >= MAX_ENTRIES) releaseAll();
        Raster r = baker.bake();
        NativeImage image = new NativeImage(NativeImage.Format.RGBA, r.w(), r.h(), false);
        for (int y = 0; y < r.h(); y++) {
            for (int x = 0; x < r.w(); x++) {
                int p = r.argb()[y * r.w() + x];
                image.setPixel(x, y, p);
            }
        }
        Identifier id = Identifier.fromNamespaceAndPath(Constants.MOD_ID, "vector/" + (serial++));
        DynamicTexture texture = new DynamicTexture(id::toString, image) {
            {
                // 线性采样不许在贴图边缘读到对面:夹在边上
                this.sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
            }
        };
        tm.register(id, texture);
        Baked baked = new Baked(id, r.w());
        BAKED.put(key, baked);
        return baked;
    }

    /**
     * 缓存整批丢掉。这一帧里已经提交、帧末才画的元素还拿着这些贴图,所以释放排到下一轮客户端任务里(此刻这一帧画完了),
     * 不在提交到画出来之间把贴图关掉。
     */
    private static void releaseAll() {
        Minecraft mc = Minecraft.getInstance();
        List<Identifier> retired = new ArrayList<>(BAKED.size());
        for (Baked b : BAKED.values()) retired.add(b.texture());
        BAKED.clear();
        mc.schedule(() -> retired.forEach(mc.getTextureManager()::release));
    }

    private static SvgIcon svg(String name) {
        SvgIcon icon = ICONS.get(name);
        if (icon != null) return icon;
        if (name.startsWith(PROVIDER_PREFIX)) {
            String logo = ProviderLogos.of(name.substring(PROVIDER_PREFIX.length()));
            if (logo == null) throw new IllegalArgumentException("no logo for " + name);
            icon = SvgIcon.parse(logo);
        } else {
            try (InputStream in = Minecraft.getInstance().getResourceManager().open(location(name))) {
                icon = SvgIcon.parse(in);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        ICONS.put(name, icon);
        return icon;
    }

    private static Identifier location(String name) {
        return Identifier.fromNamespaceAndPath(Constants.MOD_ID, "icons/" + name + ".svg");
    }
}
