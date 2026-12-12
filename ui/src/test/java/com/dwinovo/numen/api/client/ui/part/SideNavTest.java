package com.dwinovo.numen.api.client.ui.part;

import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.RecordingSurface;
import com.dwinovo.numen.api.client.ui.frame.Frame;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 分区列只报"点了哪一项";放不下时能滚到后面的项。 */
class SideNavTest {

    private static final PanelPalette PAL = PanelPalette.of(true, PanelPalette.DEFAULT_ACCENT);
    private static final List<List<SideNav.Item>> GROUPS = List.of(
            List.of(new SideNav.Item("cfg", "spark", "Model configs"), new SideNav.Item("persona", "person", "Persona")),
            List.of(new SideNav.Item("perm", "shield", "Permissions")));

    private final Frame frame = new Frame(ms -> ms);
    private final SideNav nav = new SideNav();
    private final List<String> picked = new ArrayList<>();

    private void draw(int h) {
        frame.begin(new RecordingSurface(), PAL, 0, 0, 0);
        nav.render(frame, "Settings", GROUPS, "cfg", 0, 0, SideNav.WIDTH, h, picked::add);
    }

    @Test
    void aClickOnARowReportsItsId() {
        draw(200);
        // 标题下面第一行是 cfg,第二行是 persona;第二组隔着一截空
        assertTrue(frame.click(20, 6 + 21 + 5));
        assertTrue(frame.click(20, 6 + 21 + 19 + 5));
        assertTrue(frame.click(20, 6 + 21 + 19 * 2 + 7 + 5));
        assertEquals(List.of("cfg", "persona", "perm"), picked);
    }

    @Test
    void aColumnTooShortForItsRowsScrolls() {
        draw(40);
        assertTrue(frame.scroll(20, 20, -3), "放不下的时候这一列接滚轮");
        draw(40);
        assertTrue(frame.click(20, 30));
        assertEquals(1, picked.size(), "滚过之后露出来的是后面的项");
        assertTrue(!picked.get(0).equals("cfg"));
    }
}
