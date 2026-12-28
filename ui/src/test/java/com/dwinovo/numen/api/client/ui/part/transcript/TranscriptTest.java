package com.dwinovo.numen.api.client.ui.part.transcript;

import com.dwinovo.numen.api.client.ui.Ease;
import com.dwinovo.numen.api.client.ui.HeadMotion;
import com.dwinovo.numen.api.client.ui.IDrawSurface;
import com.dwinovo.numen.api.client.ui.NumenTheme;
import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.RecordingSurface;
import com.dwinovo.numen.api.client.ui.frame.Frame;
import com.dwinovo.numen.api.client.ui.part.AskCards;
import com.dwinovo.numen.api.client.ui.part.Avatar;
import com.dwinovo.numen.api.client.ui.richtext.Doc;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 对话流:给它块,它排成一列、合并连发、接点击与滚轮;不验像素。 */
class TranscriptTest {

    private static final PanelPalette PAL = PanelPalette.of(true, PanelPalette.DEFAULT_ACCENT);
    private static final NumenTheme.Colors COLORS = NumenTheme.DARK.colors();
    private static final int W = 300, H = 200, TOP = 2;

    private final RecordingSurface surface = new RecordingSurface();
    private final Frame frame = new Frame(ms -> ms);
    private final List<String> events = new ArrayList<>();
    private int faces;

    private final Avatar.Face face = new Avatar.Face() {
        @Override
        public void head(IDrawSurface s, String place, boolean busy, HeadMotion.Look look, long nowMs, float x, float y,
                         float size, int tint) {
            faces++;
        }

        @Override
        public void flat(IDrawSurface s, int x, int y, int size) {
            faces++;
        }
    };

    private final Transcript transcript = new Transcript(new Transcript.Listener() {
        @Override public void say(String suggestion) { events.add("say " + suggestion); }
        @Override public void openSettings() { events.add("settings"); }
        @Override public void openLink(String url) { events.add("link " + url); }
        @Override public void reachedTop() { events.add("top"); }
    }, new AskCards.Listener() {
        @Override public void deny(Object key, String reason) { }
        @Override public void allowAlways(Object key) { }
        @Override public void allowOnce(Object key) { events.add("once " + key); }
        @Override public void pick(Object key, int option) { }
        @Override public void other(Object key, String text) { }
        @Override public void submit(Object key) { }
        @Override public void next(Object key) { }
        @Override public void decline(Object key) { }
        @Override public void back(Object key) { }
    }, () -> null, () -> COLORS);

    private Transcript.Speaker speaker(String key, String name) {
        return new Transcript.Speaker(key, name, face);
    }

    private Transcript.Bubble hers(Transcript.Speaker who, String text, int entry) {
        return new Transcript.Bubble(false, who, Doc.plain(text), Transcript.Ink.TEXT, Transcript.Fill.HERS, entry, text, null,
                who.key(), List.of());
    }

    private static Transcript.Model model(List<Transcript.Block> blocks, boolean group, int entries, Transcript.Welcome welcome) {
        return new Transcript.Model(blocks, group, false, entries, "top", welcome, false, "Settings", new Transcript.ClearedPictures(id -> false, ""));
    }

    private void draw(Transcript.Model m, long now) {
        surface.texts.clear();
        frame.begin(surface, PAL, 0, 0, now);
        transcript.render(frame, m, 0, 0, W, H, TOP);
    }

    @Test
    void aRunOfBlocksFromOnePersonIsNamedOnce() {
        Transcript.Speaker ember = speaker("c:ember", "Ember"), moss = speaker("c:moss", "Moss");
        draw(model(List.of(hers(ember, "one", 0), hers(ember, "two", 1), hers(moss, "three", 2)), true, 3, null), 0);
        assertEquals(1, surface.texts.stream().filter("Ember"::equals).count());
        assertEquals(1, surface.texts.stream().filter("Moss"::equals).count());
        assertEquals(2, faces);
        assertTrue(surface.texts.containsAll(List.of("one", "two", "three")));
    }

    @Test
    void whoHasReadUpToASentenceIsDrawnBesideItAndTheRestIsACount() {
        Transcript.Speaker ember = speaker("c:ember", null);
        List<Transcript.Seen> four = List.of(new Transcript.Seen("a", face), new Transcript.Seen("b", face),
                new Transcript.Seen("c", face), new Transcript.Seen("d", face));
        Transcript.Bubble read = new Transcript.Bubble(false, ember, Doc.plain("one"), Transcript.Ink.TEXT, Transcript.Fill.HERS, 0,
                "one", null, "Ember", four);
        draw(new Transcript.Model(List.of(read, hers(ember, "two", 1)), false, true, 2, "top", null, false, "Settings", new Transcript.ClearedPictures(id -> false, "")), 0);
        assertEquals(3, faces, "three faces, the fourth reader is a count");
        assertTrue(surface.texts.contains("+1"));
    }

    @Test
    void aNoticeBreaksTheRun() {
        Transcript.Speaker ember = speaker("c:ember", "Ember");
        draw(model(List.of(hers(ember, "one", 0), new Transcript.Notice("Persona switched"), hers(ember, "two", 1)), true, 2,
                null), 0);
        assertEquals(2, surface.texts.stream().filter("Ember"::equals).count());
    }

    @Test
    void justTheTwoOfThemNamesNobody() {
        draw(model(List.of(hers(speaker("c:ember", null), "hello", 0)), false, 1, null), 0);
        assertEquals(List.of("hello"), surface.texts);
        assertEquals(0, faces);
    }

    @Test
    void aPictureTheServerNoLongerHasShowsTheLabelInsideItsFrame() {
        Transcript.Speaker ember = speaker("c:ember", null);
        Transcript.Bubble said = new Transcript.Bubble(false, ember, Doc.plain("look"), Transcript.Ink.TEXT, Transcript.Fill.HERS, 0,
                "look", null, ember.key(), List.of(), List.of("gone", "here"));
        draw(new Transcript.Model(List.of(said), false, false, 1, "top", null, false, "Settings",
                new Transcript.ClearedPictures("gone"::equals, "Cleared")), 0);

        assertEquals(1, surface.texts.stream().filter("Cleared"::equals).count(), "only the picture that is gone");
    }

    private Transcript.Model working() {
        Transcript.Speaker ember = speaker("c:ember", null);
        return model(List.of(new Transcript.Process(ember, "p1", new Transcript.Head("2 steps", false, "1:03", false),
                List.of(new Transcript.Step(null, false, "thinking about iron", "", false, false, null),
                        new Transcript.Step("c1", true, "Walk east", "14s", false, false, "arrived at the ravine")), 0)),
                false, 1, null);
    }

    @Test
    void aProcessIsOneQuietLineUntilItsHeadIsClicked() {
        draw(working(), 0);
        assertTrue(surface.texts.contains("2 steps"));
        assertFalse(surface.texts.contains("Walk east"));

        assertTrue(transcript.click(frame, 10, TOP + 5));
        draw(working(), 16);
        draw(working(), 16 + Ease.T3);
        assertTrue(surface.texts.containsAll(List.of("2 steps", "thinking about iron", "Walk east", "14s")));
        assertFalse(surface.texts.contains("arrived at the ravine"));
        assertFalse(transcript.pinned(), "opening a fold leaves the view where it was");

        // 步骤区:收起行 16、上外距 2、思考一行 16、缝 1,之后是那次调用
        assertTrue(transcript.click(frame, 50, TOP + 16 + 2 + 17 + 5));
        draw(working(), 32 + Ease.T3);
        draw(working(), 32 + 2 * Ease.T3);
        assertTrue(surface.texts.contains("arrived at the ravine"));
        assertEquals(0, surface.scissorDepth);
        assertEquals(0, surface.alphaDepth);
    }

    /** 她刚开始等模型:只有活着的那一行,没有箭头,点了也不展开。 */
    @Test
    void aProcessWithNoStepsYetIsJustItsLiveLine() {
        Transcript.Speaker ember = speaker("c:ember", null);
        Transcript.Model waiting = model(List.of(new Transcript.Process(ember, "p1",
                new Transcript.Head("Thinking", true, "0:02", false), List.of(), -1)), false, 0, null);
        draw(waiting, 0);
        assertTrue(surface.texts.contains("0:02"));
        assertTrue(surface.icons.contains("spinner"));
        assertFalse(surface.icons.contains("right"));
        assertFalse(transcript.click(frame, 10, TOP + 5), "nothing to open");
    }

    /** 点不开的一行原地收成结果:换上它自己的图标,结果放不下就折行、行高跟着长。 */
    @Test
    void aLineWithNoStepsSettlesInPlaceIntoItsResultAndWrapsIt() {
        Transcript.Speaker ember = speaker("c:ember", null);
        draw(model(List.of(new Transcript.Process(ember, "held", new Transcript.Head("Fighting", true, "0:08", false), List.of(), -1)),
                false, 0, null), 0);
        assertTrue(surface.icons.contains("spinner"));

        String result = "Fight over: defeated Zombie 3, Skeleton 2, Creeper 1, Spider 4, health 14/20";
        Transcript.Model done = model(List.of(new Transcript.Process(ember, "held",
                new Transcript.Head(result, false, "0:14", false, "sword"), List.of(), -1), hers(ember, "after", -1)), false, 0, null);
        surface.icons.clear();
        draw(done, 16);
        draw(done, 16 + Ease.T3);
        assertTrue(surface.icons.contains("sword"));
        assertEquals(result, String.join("", surface.texts.subList(0, surface.texts.indexOf("0:14"))), "all of it, over several rows");
        assertTrue(surface.texts.indexOf("0:14") > 1, "more than one row");
        assertFalse(transcript.click(frame, 10, TOP + 5), "nothing to open");
    }

    /** 转圈图标按墙上钟的时刻转:一帧过去就转过一截,一圈 800 毫秒。 */
    @Test
    void theSpinnerTurnsFromOneFrameToTheNextOnTheWallClock() {
        long wall = 1_796_100_000_000L;
        assertEquals(7.2f, Ease.spin(wall + 16) - Ease.spin(wall), 0.01f);
        assertEquals(Ease.spin(wall), Ease.spin(wall + 800), 0.01f);
    }

    /** 她开口了,等模型的那一行不在对话里了:它在原地淡出,淡完就没了。 */
    @Test
    void aProcessLineThatLeavesFadesOutWhereItWas() {
        Transcript.Speaker ember = speaker("c:ember", null);
        draw(model(List.of(new Transcript.Process(ember, "p1", new Transcript.Head("Thinking", true, "0:02", false), List.of(), -1)),
                false, 0, null), 0);
        Transcript.Model spoke = model(List.of(hers(ember, "hi", -1)), false, 0, null);
        draw(spoke, 16);
        assertTrue(surface.texts.contains("0:02"), "still there, fading");
        draw(spoke, 16 + Ease.T1);
        assertFalse(surface.texts.contains("0:02"));
        assertEquals(0, surface.scissorDepth);
        assertEquals(0, surface.alphaDepth);
    }

    @Test
    void aBlockThatArrivesLaterFliesIn() {
        Transcript.Speaker ember = speaker("c:ember", null);
        draw(model(List.of(hers(ember, "old", 0)), false, 1, null), 0);
        Transcript.Model two = model(List.of(hers(ember, "old", 0), hers(ember, "new", 1)), false, 2, null);
        draw(two, 100);
        assertFalse(surface.texts.contains("new"), "it has not started to appear in the frame it arrives");
        draw(two, 200);
        assertTrue(surface.texts.contains("new"));
        assertEquals(0, surface.poseDepth);
        assertEquals(0, surface.alphaDepth);
    }

    @Test
    void aLongConversationOpensAtItsEndAndTheWheelLetsGo() {
        Transcript.Speaker ember = speaker("c:ember", null);
        List<Transcript.Block> many = new ArrayList<>();
        for (int i = 0; i < 30; i++) many.add(hers(ember, "line " + i, i));
        draw(model(many, false, 30, null), 0);
        assertTrue(surface.texts.contains("line 29"));
        assertFalse(surface.texts.contains("line 0"));
        assertTrue(transcript.pinned());

        transcript.scroll(1);
        assertFalse(transcript.pinned());
        transcript.scroll(1000);
        assertEquals(List.of("top"), events);
    }

    @Test
    void theWelcomePageSaysItsSuggestion() {
        Transcript.Welcome welcome = new Transcript.Welcome("ember", face, false, "Ember", "Scout · haiku", List.of("Follow me"));
        draw(model(List.of(), false, 0, welcome), 0);
        assertTrue(surface.texts.containsAll(List.of("§lEmber", "Scout · haiku", "Follow me")));
        assertTrue(transcript.click(frame, 148, 139));
        assertEquals(List.of("say Follow me"), events);
    }

    @Test
    void theFailureCardOpensSettings() {
        draw(model(List.of(new Transcript.Failure("Interrupted: model unreachable")), false, 1, null), 0);
        assertTrue(surface.texts.contains("Interrupted: model unreachable"));
        assertTrue(transcript.click(frame, 240, 15));
        assertEquals(List.of("settings"), events);
    }

    @Test
    void aLinkInABubbleOpens() {
        Doc body = new Doc(List.of(Doc.Para.of(List.of(Doc.Run.of("see "), new Doc.Run("docs", 0, "https://example.org")))));
        Transcript.Speaker ember = speaker("c:ember", null);
        draw(model(List.of(new Transcript.Bubble(false, ember, body, Transcript.Ink.TEXT, Transcript.Fill.HERS, 0, "see docs", null,
                "Ember", List.of())), false, 1, null), 0);
        assertTrue(transcript.click(frame, 40, 10));
        assertFalse(transcript.click(frame, 15, 10), "the words before the link are not a link");
        assertEquals(List.of("link https://example.org"), events);
        assertEquals("see docs", transcript.bubbleAt(15, 10).raw());
    }

    @Test
    void aPermissionCardAnswersThroughItsOwnListener() {
        Transcript.Speaker ember = speaker("c:ember", null);
        AskCards.Permission card = new AskCards.Permission("perm", true, "brk", "Break blocks", "May I?", "", "No", "Always", "Yes",
                "Why not", new AskCards.Summary("check", AskCards.Tone.OK, "Allowed", ""));
        draw(model(List.of(new Transcript.Card(ember, card, 0)), false, 0, null), 0);
        // 卡从左缘 2 起、宽 292:三颗按钮一排,最右一颗是"允许"
        assertTrue(transcript.click(frame, 280, TOP + 2 + 7 + 14 + 10 + 7 + 9));
        assertEquals(List.of("once perm"), events);
    }

    @Test
    void picturesInABubbleWrapIntoSlotsThatOpenByClick() {
        Transcript.Speaker ember = speaker("c:ember", null);
        List<String> pics = List.of("p1", "p2", "p3", "p4", "p5", "p6", "p7", "p8");
        Transcript.Bubble only = new Transcript.Bubble(true, ember, new Doc(List.of()), Transcript.Ink.ON_ACCENT,
                Transcript.Fill.OWN, 0, null, null, "Ember", List.of(), pics);
        draw(model(List.of(only), false, 1, null), 0);
        List<Transcript.PictureSlot> slots = transcript.pictureSlots();
        assertEquals(pics.size(), slots.size());
        // 气泡里一行放得下三张(内宽 200,一张 48、缝 3):第四张换到下一行,纵向隔一张加一道缝
        Transcript.PictureSlot first = slots.get(0), fourth = slots.get(3);
        assertEquals(3, slots.stream().filter(s -> s.y() == first.y()).count());
        assertEquals(first.y() + 48 + 3, fourth.y());
        assertEquals("p1", transcript.pictureAt(first.x() + 1, first.y() + 1).id());
        assertNull(transcript.pictureAt(first.x() + 49, first.y() + 1), "两张之间的缝不认");
    }

    @Test
    void scrollingDownAtTopDoesNotFireReachedTopAndEmptyScrollDoesNotCrash() {
        Transcript.Speaker ember = speaker("c:ember", null);
        List<Transcript.Block> many = new ArrayList<>();
        for (int i = 0; i < 30; i++) many.add(hers(ember, "line " + i, i));
        draw(model(many, false, 30, null), 0);
        transcript.scroll(1000);
        assertEquals(List.of("top"), events);
        events.clear();
        transcript.scroll(0);
        assertTrue(events.isEmpty());
        transcript.scroll(-1);
        assertTrue(events.isEmpty());
    }

    @Test
    void removedProcessAndChecklistEntriesAreCleanedUp() {
        Transcript.Speaker ember = speaker("c:ember", null);
        ProcessBlock pb = new ProcessBlock(() -> {});
        pb.syncPresence(List.of(new Transcript.Process(ember, "p1",
                new Transcript.Head("Done", false, "0:01", false), List.of(), -1)), false, 0);
        ChecklistBlock cb = new ChecklistBlock();
        java.util.Set<String> live = new java.util.HashSet<>();
        cb.settle(new Transcript.Checklist(ember, "c1", "Plan",
                List.of(new Transcript.CheckItem("step", Transcript.Check.DONE)), 0), false, 0, live);
        assertEquals(1, cb.tickedSize());
        cb.retainKeys(java.util.Set.of());
        assertEquals(0, cb.tickedSize());
        pb.syncPresence(List.of(), false, 1000);
        assertEquals(0, pb.layerMapSize());
    }
}
