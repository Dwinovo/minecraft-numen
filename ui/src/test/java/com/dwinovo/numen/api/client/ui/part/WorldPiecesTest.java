package com.dwinovo.numen.api.client.ui.part;

import com.dwinovo.numen.api.client.ui.Ease;
import com.dwinovo.numen.api.client.ui.HeadMotion;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.RecordingSurface;
import com.dwinovo.numen.api.client.ui.frame.Frame;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 浮在世界上的几件:轮盘、快捷输入的胶囊、按住说话的胶囊,与它们出现收起的那一下。 */
class WorldPiecesTest {

    private static final PanelPalette PAL = PanelPalette.of(true, PanelPalette.DEFAULT_ACCENT);

    private final RecordingSurface surface = new RecordingSurface();
    private final Frame frame = new Frame(ms -> ms);
    private final List<String> heads = new ArrayList<>();

    private final Avatar.Face face = new Avatar.Face() {
        @Override
        public void head(IDrawSurface s, String place, boolean busy, HeadMotion.Look look, long nowMs, float x, float y,
                         float size, int tint) {
            heads.add(place);
        }

        @Override
        public void flat(IDrawSurface s, int x, int y, int size) {
            heads.add("flat");
        }
    };

    private Avatar.Model her() {
        return new Avatar.Model(List.of(face), false, true, false, false, Avatar.Dot.NONE);
    }

    private void at(long now) {
        surface.texts.clear();
        surface.icons.clear();
        surface.rects.clear();
        surface.rings.clear();
        heads.clear();
        frame.begin(surface, PAL, 0, 0, now);
    }

    // ---- 轮盘 ----

    private List<Wheel.Slot> slots(int n) {
        List<Wheel.Slot> out = new ArrayList<>();
        for (int i = 0; i < n; i++) out.add(new Wheel.Slot("c" + i, her(), "Name" + i, i == 1 ? "" : "busy"));
        return out;
    }

    /** 开一只轮盘并让它的过渡走完:最后一帧画的就是停稳的样子。 */
    private Wheel opened(List<Wheel.Slot> slots, int pointed, float cx, float cy) {
        Wheel wheel = new Wheel();
        for (long now : new long[] {0, 500, 1000}) {
            at(now);
            wheel.render(frame, slots, pointed, false, cx, cy);
        }
        return wheel;
    }

    @Test
    void upToSixSitOnSixPlacesAndMoreGetAPlaceEach() {
        assertEquals(new Wheel.Layout(6, 50f), Wheel.Layout.of(1));
        assertEquals(new Wheel.Layout(6, 50f), Wheel.Layout.of(6));
        Wheel.Layout nine = Wheel.Layout.of(9);
        assertEquals(9, nine.places());
        assertEquals(40f, nine.sector(), 1e-4f);
        assertEquals(50f, nine.radius(), "nine heads still clear each other on the prototype's ring");
        Wheel.Layout twenty = Wheel.Layout.of(20);
        assertTrue(twenty.radius() > 50f, "the ring grows once neighbours would touch");
        assertEquals(-90f, twenty.angle(0));
    }

    @Test
    void thePointerPicksByDirectionAndNobodyNearTheCentreOrOnAnEmptyPlace() {
        assertEquals(-1, Wheel.pointed(3, 4, 6), "inside the dead zone");
        assertEquals(0, Wheel.pointed(0, -40, 6));
        assertEquals(1, Wheel.pointed(40 * Math.cos(Math.toRadians(-30)), 40 * Math.sin(Math.toRadians(-30)), 6));
        assertEquals(3, Wheel.pointed(0, 40, 6));
        assertEquals(5, Wheel.pointed(-40 * Math.cos(Math.toRadians(30)), -40 * Math.sin(Math.toRadians(30)), 6));
        assertEquals(-1, Wheel.pointed(0, 40, 2), "the place straight down is empty with two companions");
        assertEquals(4, Wheel.pointed(0, 40, 8), "eight places: straight down is the fifth");
        assertEquals(-1, Wheel.pointed(0, -40, 0));
    }

    @Test
    void theWheelDrawsItsRingHubWedgeFacesAndTheNameOfWhoIsPointedAt() {
        Wheel wheel = opened(slots(3), 2, 200, 150);
        assertEquals(6, surface.rings.size(), "ring, wedge, hub and a hairline on each of the three edges");
        RecordingSurface.Ring ring = surface.rings.get(0), wedge = surface.rings.get(1), hub = surface.rings.get(2);
        assertEquals(31f, ring.inner());
        assertEquals(69f, ring.outer());
        assertEquals(360f, ring.sweepDeg());
        assertEquals(0f, wedge.startDeg(), 1e-3f, "the third place sits at 30°, its wedge spans 0° to 60°");
        assertEquals(60f, wedge.sweepDeg(), 1e-3f);
        assertEquals(27f, hub.outer());
        assertEquals(0f, hub.inner());
        float hair = surface.hairline();
        assertEquals(List.of(69f - hair, 31f, 27f - hair), surface.rings.subList(3, 6).stream().map(RecordingSurface.Ring::inner).toList());
        assertEquals(List.of(69f, 31f + hair, 27f), surface.rings.subList(3, 6).stream().map(RecordingSurface.Ring::outer).toList());
        assertEquals(List.of("wheel:c0", "wheel:c1", "wheel:c2"), heads);
        assertEquals(List.of("§lName2", "busy"), surface.texts);
        assertEquals(0, surface.poseDepth);
        assertEquals(0, surface.alphaDepth);
        assertFalse(wheel.gone(1000));
    }

    @Test
    void nobodyPointedAtMeansNoWedgeAndNoName() {
        Wheel wheel = opened(slots(3), -1, 200, 150);
        assertEquals(5, surface.rings.size(), "no wedge");
        assertTrue(surface.texts.isEmpty());
    }

    @Test
    void theWedgeTurnsTheShortWayRound() {
        Wheel wheel = opened(slots(6), 0, 0, 0);
        at(1001);
        wheel.render(frame, slots(6), 5, false, 0, 0);
        at(3000);
        wheel.render(frame, slots(6), 5, false, 0, 0);
        assertEquals(-90f - 60f - 30f, surface.rings.get(1).startDeg(), 1e-3f, "from the top one place back, not five forward");
    }

    @Test
    void aNameWithoutANoteSitsAlone() {
        Wheel wheel = opened(slots(3), 1, 200, 150);
        assertEquals(List.of("§lName1"), surface.texts);
    }

    @Test
    void aClosingWheelFadesAndIsGone() {
        Wheel wheel = opened(slots(3), 0, 200, 150);
        at(1000);
        wheel.render(frame, slots(3), 0, true, 200, 150);
        assertFalse(wheel.gone(1000));
        at(1000 + Ease.T2 + 1);
        wheel.render(frame, slots(3), 0, true, 200, 150);
        assertTrue(wheel.gone(1000 + Ease.T2 + 1));
    }

    // ---- 出现与收起 ----

    @Test
    void aRevealIsGoneOnlyAfterItHasFadedOut() {
        Reveal reveal = new Reveal();
        assertTrue(reveal.gone(0), "never shown");
        at(0);
        reveal.to(frame, true);
        assertFalse(reveal.gone(0));
        at(1000);
        reveal.to(frame, false);
        assertFalse(reveal.gone(1000 + Ease.T2 - 1));
        assertTrue(reveal.gone(1000 + Ease.T2));
        reveal.push(frame, 10, 10);
        reveal.pop(frame);
        assertEquals(0, surface.poseDepth);
        assertEquals(0, surface.alphaDepth);
    }

    // ---- 快捷输入 ----

    @Test
    void theQuickPillDrawsItsBoxTheFaceAndLetsTheInputDrawItself() {
        QuickPill pill = new QuickPill();
        int[] input = {0};
        at(0);
        pill.render(frame, new QuickPill.Model("a", her()), 100, 200, () -> input[0]++);
        assertEquals(1, input[0]);
        assertEquals(List.of("quick:a"), heads);
        RecordingSurface.Rect box = surface.rects.get(0);
        assertEquals(QuickPill.W, box.w());
        assertEquals(QuickPill.H, box.h());
        assertEquals(PAL.panel(), box.fill());
        assertEquals(100 + 23, QuickPill.LOOK.textX(100), "the text starts right of the face");
    }

    @Test
    void changingWhoItIsForKeepsTheOldFaceUntilItHasFaded() {
        QuickPill pill = new QuickPill();
        at(0);
        pill.render(frame, new QuickPill.Model("a", her()), 100, 200, () -> { });
        at(1000);
        pill.render(frame, new QuickPill.Model("b", her()), 100, 200, () -> { });
        assertEquals(List.of("quick:a", "quick:b"), heads);
        at(1000 + Ease.T3 + 1);
        pill.render(frame, new QuickPill.Model("b", her()), 100, 200, () -> { });
        assertEquals(List.of("quick:b"), heads);
    }

    @Test
    void aSentPillCollapsesCarryingTheSentenceAwayAndIsThenSpent() {
        QuickPill pill = new QuickPill();
        int[] input = {0};
        at(0);
        pill.render(frame, new QuickPill.Model("a", her()), 100, 200, () -> input[0]++);
        pill.send("hello there");
        at(1000);
        pill.render(frame, new QuickPill.Model("a", her()), 100, 200, () -> input[0]++);
        assertEquals(1, input[0], "the input no longer draws once sent");
        assertTrue(surface.texts.contains("hello there"));
        assertEquals(List.of("up"), surface.icons);
        assertFalse(pill.spent(frame));
        at(1000 + Ease.T3 + 1);
        pill.render(frame, new QuickPill.Model("a", her()), 100, 200, () -> input[0]++);
        assertEquals(20f, surface.rects.get(0).w(), "only the face is left");
        assertTrue(surface.texts.isEmpty());
        assertTrue(pill.spent(frame));
        assertEquals(0, surface.poseDepth);
        assertEquals(0, surface.alphaDepth);
        assertEquals(0, surface.scissorDepth);
    }

    // ---- 按住说话 ----

    private TalkPill.Model talk(TalkPill.Stage stage, float level, String heard, long elapsed) {
        return new TalkPill.Model("a", her(), stage, level, heard, elapsed);
    }

    private long bars() {
        return surface.rects.stream().filter(r -> r.w() <= 1.5f).count();
    }

    @Test
    void whileListeningThePillShowsTheDotTheFaceTheBarsAndTheClock() {
        TalkPill pill = new TalkPill();
        at(5000);
        pill.render(frame, talk(TalkPill.Stage.LISTENING, 0.8f, "", 65_000), 200, 300);
        assertEquals(List.of("talk:a"), heads);
        assertEquals(16, bars());
        assertEquals(List.of("1:05"), surface.texts);
        RecordingSurface.Rect box = surface.rects.get(0);
        assertEquals(22f, box.h());
        assertEquals(300 - 22, box.y());
        assertEquals(200f, box.x() + box.w() / 2f, 1e-3f);
    }

    @Test
    void whatWasHeardSitsBeforeTheClockAndIsCutWhenLong() {
        TalkPill pill = new TalkPill();
        at(5000);
        pill.render(frame, talk(TalkPill.Stage.LISTENING, 0.5f, "bring me bread", 3_000), 200, 300);
        assertEquals(List.of("bring me bread", "0:03"), surface.texts);
        at(5016);
        pill.render(frame, talk(TalkPill.Stage.LISTENING, 0.5f, "x".repeat(60), 3_000), 200, 300);
        assertTrue(surface.texts.get(0).endsWith("…"));
        assertTrue(surface.textWidth(surface.texts.get(0)) <= 150);
    }

    @Test
    void theBarsFollowTheLevelAndStayFlatInSilence() {
        TalkPill quiet = new TalkPill(), loud = new TalkPill();
        at(9000);
        quiet.render(frame, talk(TalkPill.Stage.LISTENING, 0f, "", 0), 200, 300);
        at(9090);
        quiet.render(frame, talk(TalkPill.Stage.LISTENING, 0f, "", 0), 200, 300);
        assertTrue(surface.rects.stream().filter(r -> r.w() <= 1.5f).allMatch(r -> r.h() == 2f));
        at(9000);
        loud.render(frame, talk(TalkPill.Stage.LISTENING, 1f, "", 0), 200, 300);
        at(9179);
        loud.render(frame, talk(TalkPill.Stage.LISTENING, 1f, "", 0), 200, 300);
        assertTrue(surface.rects.stream().filter(r -> r.w() <= 1.5f).anyMatch(r -> r.h() > 4f));
        assertTrue(surface.rects.stream().filter(r -> r.w() <= 1.5f).allMatch(r -> r.h() <= 13f));
    }

    @Test
    void afterReleaseTheBarsFoldAwayAndTheMarkTurnsIntoASpinnerThenACheck() {
        TalkPill pill = new TalkPill();
        at(5000);
        pill.render(frame, talk(TalkPill.Stage.LISTENING, 0.8f, "", 1_000), 200, 300);
        float listeningW = surface.rects.get(0).w();
        at(5100);
        pill.render(frame, talk(TalkPill.Stage.WORKING, 0f, "", 1_100), 200, 300);
        at(5100 + Ease.T3 + 1);
        pill.render(frame, talk(TalkPill.Stage.WORKING, 0f, "", 1_100), 200, 300);
        assertEquals(0, bars());
        assertEquals(List.of("spinner"), surface.icons);
        assertEquals(listeningW - 46f + 4f, surface.rects.get(0).w(), 1e-3f, "the bars are gone, the mark is an icon now");
        at(7000);
        pill.render(frame, talk(TalkPill.Stage.SENT, 0f, "bring me bread", 1_100), 200, 300);
        at(7000 + Ease.T3 + 1);
        pill.render(frame, talk(TalkPill.Stage.SENT, 0f, "bring me bread", 1_100), 200, 300);
        assertEquals(List.of("check"), surface.icons);
        assertEquals(List.of("bring me bread", "0:01"), surface.texts);
    }
}
