package com.dwinovo.numen.api.client.ui.part;

import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.RecordingSurface;
import com.dwinovo.numen.api.client.ui.frame.Frame;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class BrowseKitTest {
    private final Frame frame = new Frame(ms -> ms);
    private final RecordingSurface surface = new RecordingSurface();
    private final PanelPalette palette = PanelPalette.of(false, PanelPalette.DEFAULT_ACCENT);

    @Test void fileRowsKeepNamesAndSizesSeparateAndTipsInsideTheViewport() {
        String folder = "toolbox/references/examples/";
        String file = "示例🌲_very_long_name.lua";
        frame.begin(surface, palette, 0);
        frame.pushClip(0, 6, 111, 20);
        int y = BrowseKit.folder(frame, 0, 0, 111, folder);
        int height = BrowseKit.file(frame, 0, y, 111, folder, file, 1234);
        frame.popClip();
        assertEquals(List.of("folder"), surface.icons);
        assertTrue(surface.textWidth(surface.texts.get(0)) < 111);
        assertEquals(List.of("示例….lua", "1234 B"), surface.texts.subList(1, 3));
        assertNull(frame.tipAt(10, 5));
        assertEquals(folder, frame.tipAt(10, 6));
        assertEquals(folder + file, frame.tipAt(110, y));
        assertNull(frame.tipAt(110, 26));

        assertEquals(height, BrowseKit.file(frame, 0, 40, 120, "", "river-guide.md", 12));
        assertEquals("river-guide.md", surface.texts.get(3));
        assertEquals("river-guide.md", frame.tipAt(1, 41));
    }

    @Test void clippedRowKeepsItsActionSeparateFromNavigation() {
        List<String> calls = new ArrayList<>();
        frame.begin(surface, palette, 0);
        frame.pushClip(0, 10, 200, 20);
        BrowseKit.row(frame, "row", 5, 0, 190, "book", palette.accent(), "Title", "Author", "Summary",
                false, () -> calls.add("detail"));
        BrowseKit.action(frame, "get", 195 - BrowseKit.ACTION, 11, "download", palette.accent(), "Get",
                () -> calls.add("install"));
        frame.popClip();
        assertTrue(surface.texts.contains("Summary"));
        assertTrue(frame.click(12, 17));
        assertTrue(frame.click(180, 18));
        assertEquals("Get", frame.tipAt(180, 18));
        assertFalse(frame.click(180, 31));
        assertFalse(frame.click(100, 6));
        assertEquals(List.of("detail", "install"), calls);
    }

    @Test void narrowTabsStayInsideTheHeaderAndIgnoreTheActiveTab() {
        List<Integer> picks = new ArrayList<>();
        frame.begin(surface, palette, 0);
        BrowseKit.tabs(frame, "tabs", 50, 0, 120, 24,
                List.of("All", "Skills", "Personas", "Plugins"), 1, picks::add);
        frame.click(51, 10);
        frame.click(89, 10);
        frame.click(169, 10);
        assertFalse(frame.click(170, 10));
        assertEquals(List.of(0, 3), picks);
        for (String label : surface.texts) assertTrue(surface.textWidth(label) <= 30);
    }
}
