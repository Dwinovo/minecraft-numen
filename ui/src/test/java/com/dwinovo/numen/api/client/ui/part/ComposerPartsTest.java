package com.dwinovo.numen.api.client.ui.part;

import com.dwinovo.numen.api.client.ui.Ease;
import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.RecordingSurface;
import com.dwinovo.numen.api.client.ui.frame.Frame;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 输入行的框与右边那一格、它上方的命令菜单。 */
class ComposerPartsTest {

    private static final PanelPalette PAL = PanelPalette.of(true, PanelPalette.DEFAULT_ACCENT);

    private final RecordingSurface surface = new RecordingSurface();
    private final Frame frame = new Frame(ms -> ms);
    private int acted;
    private int inputDrawn;

    private void compose(Composer composer, Composer.Act act, EnumSet<Composer.Act> enabled, String tip) {
        frame.begin(surface, PAL, 0, 0, 0);
        composer.render(frame, new Composer.Model(true, act, enabled, tip, null), 100, 200, 300, 20, 0f, () -> inputDrawn++, () -> acted++);
    }

    @Test
    void theActionCellDoesItsOneThing() {
        compose(new Composer(Composer.FIELD), Composer.Act.SEND, EnumSet.of(Composer.Act.SEND), "Send");
        int cellX = Composer.FIELD.actX(100, 300);
        assertTrue(frame.click(cellX + 5, 210));
        assertEquals(1, acted);
        assertEquals("Send", frame.tipAt(cellX + 5, 210));
        assertEquals(1, inputDrawn);
        assertEquals(List.of("up"), surface.icons);
    }

    @Test
    void aDisabledActionSwallowsTheClickAndHasNoTip() {
        compose(new Composer(Composer.FIELD), Composer.Act.SEND, EnumSet.noneOf(Composer.Act.class), "Send");
        int cellX = Composer.FIELD.actX(100, 300);
        assertTrue(frame.click(cellX + 5, 210));
        assertEquals(0, acted);
        assertNull(frame.tipAt(cellX + 5, 210));
    }

    @Test
    void aBareLookLeavesTheFrameToItsHost() {
        compose(new Composer(new Composer.Look(false, 23, 3)), Composer.Act.SEND, EnumSet.of(Composer.Act.SEND), "Send");
        assertTrue(surface.rects.stream().noneMatch(r -> r.w() == 300), "no field frame of its own");
        assertTrue(frame.click(100 + 300 - 3 - 8, 210));
        assertEquals(1, acted);
    }

    @Test
    void theTextSitsBetweenTheLeftPaddingAndTheActionCell() {
        assertEquals(109, Composer.FIELD.textX(100));
        assertEquals(Composer.FIELD.actX(100, 300), Composer.FIELD.textX(100) + Composer.FIELD.textW(300));
    }

    private static final List<CommandMenu.Row> ROWS = List.of(
            new CommandMenu.Row("/clear", "Start over", true, true),
            new CommandMenu.Row("/skills", "Turn skills on and off", true, false),
            new CommandMenu.Row("/usage", "Needs a model", false, false));

    @Test
    void theMenuListsItsCandidatesOnceItHasFadedIn() {
        CommandMenu menu = new CommandMenu();
        frame.begin(surface, PAL, 0, 0, 0);
        menu.render(frame, ROWS, 0, true, 100, 200, 300);
        assertTrue(surface.texts.isEmpty(), "still below the opacity it is drawn at");
        frame.begin(surface, PAL, 0, 0, Ease.T2);
        menu.render(frame, ROWS, 0, true, 100, 200, 300);
        assertTrue(surface.texts.containsAll(List.of("/clear", "/skills", "/usage", "Needs a model")));
        assertEquals(0, surface.poseDepth);
        assertEquals(0, surface.alphaDepth);
    }

    @Test
    void aClosedMenuKeepsDrawingItsLastScreenWhileItFades() {
        CommandMenu menu = new CommandMenu();
        frame.begin(surface, PAL, 0, 0, 0);
        menu.render(frame, ROWS, 1, true, 100, 200, 300);
        frame.begin(surface, PAL, 0, 0, Ease.T2);
        menu.render(frame, ROWS, 1, true, 100, 200, 300);
        surface.texts.clear();
        frame.begin(surface, PAL, 0, 0, Ease.T2 + 16);
        menu.render(frame, List.of(), 0, false, 100, 200, 300);
        assertTrue(surface.texts.contains("/skills"));
        surface.texts.clear();
        frame.begin(surface, PAL, 0, 0, Ease.T2 * 3);
        menu.render(frame, List.of(), 0, false, 100, 200, 300);
        assertTrue(surface.texts.isEmpty());
    }

    @Test
    void theMenuIsAsTallAsItsVisibleRows() {
        assertEquals(0, CommandMenu.height(0));
        assertEquals(3 * 18 + 6, CommandMenu.height(3));
    }
}
