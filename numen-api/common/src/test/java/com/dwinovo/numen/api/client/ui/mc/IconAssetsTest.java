package com.dwinovo.numen.api.client.ui.mc;

import com.dwinovo.numen.api.agent.catalog.BundledSnapshot;
import com.dwinovo.numen.api.agent.catalog.ProviderLogos;
import com.dwinovo.numen.api.client.ui.svg.SvgIcon;
import com.dwinovo.numen.api.client.ui.svg.SvgRaster;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 随包的 SVG 都读得懂、画得出东西:图标文件(以及 {@link Sprites} 起的每个名字都有文件),与每一家的标志。 */
class IconAssetsTest {

    private static int covered(int[] px) {
        int n = 0;
        for (int p : px) if ((p >>> 24) > 0) n++;
        return n;
    }

    private static SvgIcon icon(String name) throws IOException {
        try (InputStream in = IconAssetsTest.class.getResourceAsStream("/assets/numen/icons/" + name + ".svg")) {
            assertNotNull(in, "missing icon file " + name + ".svg");
            return SvgIcon.parse(in);
        }
    }

    @Test
    void everyNameInSpritesIsAFileThatDrawsSomething() throws Exception {
        int seen = 0;
        for (Field f : Sprites.class.getDeclaredFields()) {
            if (!Modifier.isStatic(f.getModifiers()) || f.getType() != String.class) continue;
            String name = (String) f.get(null);
            assertTrue(covered(SvgRaster.rasterize(icon(name), 24)) > 10, name + " draws nothing");
            seen++;
        }
        assertTrue(seen > 30, "found only " + seen + " icon names");
    }

    @Test
    void everyIconFileIsReadable() throws Exception {
        Path dir = Path.of("src/main/resources/assets/numen/icons");
        try (Stream<Path> files = Files.list(dir)) {
            List<Path> svgs = files.filter(p -> p.toString().endsWith(".svg")).toList();
            assertTrue(svgs.size() > 50);
            for (Path p : svgs) {
                String name = p.getFileName().toString().replace(".svg", "");
                assertTrue(covered(SvgRaster.rasterize(icon(name), 24)) > 5, name + " draws nothing");
            }
        }
    }

    @Test
    void everyBundledProviderLogoDrawsAMark() {
        int seen = 0;
        for (String id : BundledSnapshot.INSTANCE.providers().keySet()) {
            String svg = ProviderLogos.of(id);
            if (svg == null) continue;
            int px = covered(SvgRaster.rasterize(SvgIcon.parse(svg), 32));
            assertTrue(px > 20, id + " logo draws nothing");
            seen++;
        }
        assertTrue(seen > 100, "found only " + seen + " logos");
    }
}
