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

/** 聊天页的三块零件:给它们记录,它们登记对的可点处、报对的事件;不验像素。 */
class ChatPartsTest {

    private static final PanelPalette PAL = PanelPalette.of(true, PanelPalette.DEFAULT_ACCENT);
    private static final int PW = 426, PH = 280;

    private final RecordingSurface surface = new RecordingSurface();
    private final Frame frame = new Frame(ms -> ms);
    private final List<String> events = new ArrayList<>();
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

    private final Rail.Listener railEvents = new Rail.Listener() {
        @Override public void open(String rowId) { events.add("open " + rowId); }
        @Override public void add(int x, int y) { events.add("add"); }
        @Override public void settings() { events.add("settings"); }
        @Override public void collapse(boolean collapsed) { events.add("collapse " + collapsed); }
    };

    private Rail.Model rail(boolean collapsed) {
        return new Rail.Model(List.of(
                new Rail.Row("a", her(), null, "Ember", "Here you go", Rail.Tone.NORMAL, "8m", Rail.Badge.NONE, true),
                new Rail.Row("b", her(), null, "Moss", "Harvesting", Rail.Tone.WAITING, "?", Rail.Badge.WAITING, false)),
                collapsed, "New companion", "Settings", "Collapse");
    }

    @Test
    void railRowsFooterAndToggleReportWhatWasClicked() {
        Rail rail = new Rail();
        frame.begin(surface, PAL, 0, 0, 0);
        rail.render(frame, rail(false), 0, 0, PW, PH, railEvents);
        assertTrue(frame.click(50, 40));     // 第一行
        assertTrue(frame.click(50, 70));     // 第二行
        assertTrue(frame.click(50, 240));    // 新建
        assertTrue(frame.click(50, 265));    // 设置
        assertTrue(frame.click(15, 15));     // 收起的开关
        assertEquals(List.of("open a", "open b", "add", "settings", "collapse true"), events);
        assertTrue(surface.texts.contains("§lEmber"));
        assertEquals(List.of("row:a", "row:b"), heads);
        assertEquals(0, surface.scissorDepth);
    }

    @Test
    void theRailSwallowsClicksOnItsBlankAreaAndLeavesTheRestAlone() {
        Rail rail = new Rail();
        frame.begin(surface, PAL, 0, 0, 0);
        rail.render(frame, rail(false), 0, 0, PW, PH, railEvents);
        assertTrue(frame.click(60, 150));
        assertFalse(frame.click(200, 150));
        assertTrue(events.isEmpty());
    }

    @Test
    void theSearchSlotIsThereWhenExpandedAndGoneWhenCollapsed() {
        Rail open = new Rail();
        frame.begin(surface, PAL, 0, 0, 0);
        open.render(frame, rail(false), 0, 0, PW, PH, railEvents);
        assertTrue(open.searchSlot().visible());
        assertEquals(49, open.searchSlot().x());
        assertEquals(62, open.searchSlot().w());

        Frame other = new Frame(ms -> ms);
        Rail shut = new Rail();
        other.begin(surface, PAL, 0, 0, 0);
        shut.render(other, rail(true), 0, 0, PW, PH, railEvents);
        assertFalse(shut.searchSlot().visible());
        assertEquals(Rail.MINI, Rail.width(other, true));
    }

    @Test
    void aCollapsedRailNamesItsRowsInTips() {
        Rail rail = new Rail();
        frame.begin(surface, PAL, 0, 0, 0);
        rail.render(frame, rail(true), 0, 0, PW, PH, railEvents);
        assertEquals("Ember", frame.tipAt(18, 40));
        assertEquals("Collapse", frame.tipAt(15, 15));
    }

    @Test
    void theWheelScrollsALongRosterAndStopsAtItsEnd() {
        List<Rail.Entry> many = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            many.add(new Rail.Row("r" + i, her(), null, "Row " + i, "", Rail.Tone.NORMAL, "", Rail.Badge.NONE, false));
        }
        Rail.Model model = new Rail.Model(many, false, "New", "Settings", "Collapse");
        Rail rail = new Rail();
        frame.begin(surface, PAL, 0, 0, 0);
        rail.render(frame, model, 0, 0, PW, PH, railEvents);
        assertTrue(frame.scroll(50, 100, -1000));
        frame.begin(surface, PAL, 0, 0, 16);
        rail.render(frame, model, 0, 0, PW, PH, railEvents);
        assertTrue(frame.click(50, 220));   // 列表底边上那一行
        assertEquals(List.of("open r19"), events);
    }

    @Test
    void thePillTogglesThePaneAndDrawsHerHead() {
        frame.begin(surface, PAL, 0, 0, 0);
        NamePill.render(frame, new NamePill.Model("a", her(), null, "Ember", null, null, false), 120, 306, 0, () -> events.add("toggle"));
        assertTrue(frame.click(273, 16));
        assertEquals(List.of("toggle"), events);
        assertEquals(List.of("pill:a"), heads);
        assertTrue(surface.texts.contains("§lEmber"));
    }

    @Test
    void sectionsLabelTheRailAndARowWithoutAFaceShowsItsIcon() {
        Rail rail = new Rail();
        Rail.Model model = new Rail.Model(List.of(
                new Rail.Row("@requests", null, "inbox", "Requests", "2 waiting", Rail.Tone.WAITING, "2", Rail.Badge.WAITING, false),
                new Rail.Section("Companions"),
                new Rail.Row("a", her(), null, "Ember", "", Rail.Tone.NORMAL, "", Rail.Badge.NONE, false)),
                false, "New", "Settings", "Collapse");
        frame.begin(surface, PAL, 0, 0, 0);
        rail.render(frame, model, 0, 0, PW, PH, railEvents);
        assertTrue(surface.texts.contains("Companions"));
        assertEquals(List.of("row:a"), heads, "the requests row has no head");
        assertTrue(frame.click(50, 40));     // 申请那一行
        assertTrue(frame.click(50, 85));     // 节名下面的第一行
        assertFalse(events.contains("open Companions"));
        assertEquals(List.of("open @requests", "open a"), events);
    }

    @Test
    void aGroupOfRowsReportsTheRowAndItsMoreButtonSeparately() {
        ProfilePane pane = new ProfilePane();
        ProfilePane.Group members = new ProfilePane.Group("Members", List.of(
                ProfilePane.Item.face("m:alex", face, "Alex", "Player").withMore(),
                ProfilePane.Item.icon("invite", "plus", "Invite", null, ProfilePane.Tone.ADD)), "Only the owner can remove.");
        ProfilePane.Model model = new ProfilePane.Model("g", her(), "Barn crew", "2 members", List.of(members), "Close",
                "Rename");
        frame.begin(surface, PAL, 0, 0, 0);
        pane.render(frame, model, 0, 0, PW, PH, ProfilePane.WIDTH, paneEvents);
        assertTrue(surface.texts.contains("Members"));
        int left = PW - ProfilePane.WIDTH;
        assertTrue(frame.click(left + 40, 133));                        // 第一行
        assertTrue(frame.click(left + ProfilePane.WIDTH - 20, 133));    // 它的"更多"
        assertTrue(frame.click(left + 40, 159));                        // 第二行
        assertTrue(frame.click(left + 14, 14));                         // 左上角的"改"
        assertEquals(List.of("item m:alex", "more m:alex", "item invite", "edit"), events);
    }

    private final ProfilePane.Listener paneEvents = new ProfilePane.Listener() {
        @Override public void item(String id, int x, int y) { events.add("item " + id); }
        @Override public void more(String id, int x, int y) { events.add("more " + id); }
        @Override public void edit() { events.add("edit"); }
        @Override public void close() { events.add("close"); }
        @Override public void pickModel(String choiceId) { events.add("model " + choiceId); }
        @Override public void pickPersona(String choiceId) { events.add("persona " + choiceId); }
        @Override public void voice() { events.add("voice"); }
        @Override public void permissions() { events.add("permissions"); }
    };

    private ProfilePane.Model pane() {
        return new ProfilePane.Model("a", her(), "Ember", "Online", List.of(new ProfilePane.Details(
                "Persona", "None", List.of(), "Model", "haiku",
                List.of(new ProfilePane.Choice("p1", "haiku", "", null, true),
                        new ProfilePane.Choice("p2", "sonnet", "High", null, false)),
                "Voice", "None", "Permissions", "6 allow")),
                "Close", null);
    }

    @Test
    void theModelRowUnfoldsItsChoicesInPlace() {
        ProfilePane pane = new ProfilePane();
        frame.begin(surface, PAL, 0, 0, 0);
        pane.render(frame, pane(), 0, 0, PW, PH, ProfilePane.WIDTH, paneEvents);
        assertTrue(frame.click(350, 165));   // 展开之前,模型行下面是声线
        assertTrue(frame.click(350, 140));   // 点"模型":展开
        for (long now : new long[] {16, 16 + Ease.T3}) {   // 展开走完
            frame.begin(surface, PAL, 0, 0, now);
            pane.render(frame, pane(), 0, 0, PW, PH, ProfilePane.WIDTH, paneEvents);
        }
        assertTrue(frame.click(350, 180));   // 第二个模型
        assertTrue(frame.click(410, 10));    // 关闭
        assertEquals(List.of("voice", "model p2", "close"), events);
        assertEquals("sonnet · High", frame.tipAt(350, 180));
        assertTrue(surface.texts.contains("High"), "a profile's thinking level sits under its name");
        assertEquals(0, surface.scissorDepth);
    }

    @Test
    void thePersonaRowUnfoldsItsChoicesInPlace() {
        ProfilePane pane = new ProfilePane();
        ProfilePane.Model model = new ProfilePane.Model("a", her(), "Ember", "Online", List.of(new ProfilePane.Details(
                "Persona", "Default", List.of(new ProfilePane.Choice(null, "Default", "", null, true),
                        new ProfilePane.Choice("my:x", "Ember", "", null, false)),
                "Model", "haiku", List.of(), "Voice", "None", "Permissions", "6 allow")), "Close", null);
        frame.begin(surface, PAL, 0, 0, 0);
        pane.render(frame, model, 0, 0, PW, PH, ProfilePane.WIDTH, paneEvents);
        assertTrue(frame.click(350, 115));   // 点"人设":展开
        for (long now : new long[] {16, 16 + Ease.T3}) {
            frame.begin(surface, PAL, 0, 0, now);
            pane.render(frame, model, 0, 0, PW, PH, ProfilePane.WIDTH, paneEvents);
        }
        assertTrue(frame.click(350, 159));   // 第二个人设
        assertTrue(frame.click(350, 115));   // 再点"人设":收起
        assertEquals(List.of("persona my:x"), events);
    }

    @Test
    void revealingASectionGlidesItToTheTopOfThePane() {
        ProfilePane pane = new ProfilePane();
        List<ProfilePane.Item> many = new ArrayList<>();
        for (int i = 0; i < 12; i++) many.add(ProfilePane.Item.icon("n" + i, "book", "Note " + i, null, ProfilePane.Tone.NORMAL));
        ProfilePane.Model model = new ProfilePane.Model("a", her(), "Ember", "Online", List.of(
                new ProfilePane.Group("Body", List.of(ProfilePane.Item.toggle("online", true, "Online", null)), null),
                new ProfilePane.Group("Memory", many, null)), "Close", null);
        pane.reveal(1);
        for (long now : new long[] {0, 16, 16 + Ease.T3}) {   // 排一帧知道它在哪,再走完那一程
            frame.begin(surface, PAL, 0, 0, now);
            pane.render(frame, model, 0, 0, PW, PH, ProfilePane.WIDTH, paneEvents);
        }
        assertTrue(frame.click(PW - ProfilePane.WIDTH + 40, 30));   // 记忆那一组的名字下面第一行,已经在面板顶上
        assertEquals(List.of("item n0"), events);
    }

    @Test
    void aGroupsPaneHasNoRowsOfItsOwn() {
        ProfilePane pane = new ProfilePane();
        Avatar.Model group = new Avatar.Model(List.of(face, face), true, true, false, false, Avatar.Dot.NONE);
        frame.begin(surface, PAL, 0, 0, 0);
        pane.render(frame, new ProfilePane.Model("g", group, "Barn crew", "3 members", List.of(), "Close", null), 0, 0, PW, PH,
                ProfilePane.WIDTH, paneEvents);
        assertEquals(List.of("flat", "flat"), heads);
        assertFalse(surface.texts.contains("Model"));
        assertTrue(frame.click(350, 140), "the pane swallows clicks on its blank area");
        assertTrue(events.isEmpty());
    }
}
