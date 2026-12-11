package com.dwinovo.numen.api.client.ui.part;

import com.dwinovo.numen.api.client.ui.Ease;
import com.dwinovo.numen.api.client.ui.KeyCodes;
import com.dwinovo.numen.api.client.ui.NumenTheme;
import com.dwinovo.numen.api.client.ui.PanelPalette;
import com.dwinovo.numen.api.client.ui.RecordingSurface;
import com.dwinovo.numen.api.client.ui.frame.Frame;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 许可卡与提问卡:点了什么、按了什么键,报出去的是对的那件事;答完收成一行。 */
class AskCardsTest {

    private static final PanelPalette PAL = PanelPalette.of(true, PanelPalette.DEFAULT_ACCENT);
    private static final NumenTheme.Colors COLORS = NumenTheme.DARK.colors();
    private static final AskCards.Summary NONE = new AskCards.Summary("right", AskCards.Tone.MUTED, "", "");

    private final RecordingSurface surface = new RecordingSurface();
    private final Frame frame = new Frame(ms -> ms);
    private final List<String> events = new ArrayList<>();

    private final AskCards cards = new AskCards(new AskCards.Listener() {
        @Override public void deny(Object key, String reason) { events.add("deny " + key + " " + reason); }
        @Override public void allowAlways(Object key) { events.add("always " + key); }
        @Override public void allowOnce(Object key) { events.add("once " + key); }
        @Override public void pick(Object key, int option) { events.add("pick " + key + " " + option); }
        @Override public void other(Object key, String text) { events.add("other " + key + " " + text); }
        @Override public void submit(Object key) { events.add("submit " + key); }
        @Override public void next(Object key) { events.add("next " + key); }
        @Override public void decline(Object key) { events.add("decline " + key); }
        @Override public void back(Object key) { events.add("back " + key); }
    }, () -> this.live, () -> COLORS);

    /** 此刻挂着的提问。 */
    private AskCards.Question live;

    private static AskCards.Permission permission(boolean pending) {
        return new AskCards.Permission("p", pending, "brk", "Break blocks", "May I break Oak Log?", "", "No", "Always", "Yes",
                "Why not", new AskCards.Summary("check", AskCards.Tone.OK, "Allowed", "Break blocks"));
    }

    private static AskCards.Question question() {
        return new AskCards.Question("q", true, "Question", false, "Review", List.of(), "Submit", "Which wood?",
                List.of(new AskCards.Option("Oak", null, false), new AskCards.Option("Birch", "the white one", false)),
                "Other", "Tell her", false, "Next", NONE);
    }

    private void draw(AskCards.Model m, long now) {
        frame.begin(surface, PAL, 0, 0, now);
        live = m instanceof AskCards.Question q ? q : null;
        cards.beginFrame();
        cards.draw(frame, m, 0, 0, 200);
    }

    private void type(String text) {
        for (char c : text.toCharArray()) assertTrue(cards.charTyped(c));
    }

    @Test
    void thePermissionButtonsAnswerTheCard() {
        draw(permission(true), 0);
        assertTrue(frame.click(150, 50));
        assertTrue(frame.click(100, 50));
        assertEquals(List.of("once p", "always p"), events);
        assertTrue(surface.texts.contains("§lMay I break Oak Log?"));
    }

    @Test
    void denyAsksForAReasonAndEnterSendsIt() {
        draw(permission(true), 0);
        assertTrue(frame.click(20, 50));
        assertTrue(cards.typing());
        assertTrue(events.isEmpty(), "nothing is answered until the reason is sent");
        type("too close");
        assertTrue(cards.keyPressed(KeyCodes.ENTER, 0, true));
        assertEquals(List.of("deny p too close"), events);
        assertFalse(cards.typing());
    }

    @Test
    void escapeLeavesTheReasonWithoutAnswering() {
        draw(permission(true), 0);
        frame.click(20, 50);
        assertTrue(cards.keyPressed(KeyCodes.ESCAPE, 0, true));
        assertFalse(cards.typing());
        assertTrue(events.isEmpty());
    }

    @Test
    void anAnsweredCardFoldsToOneLine() {
        draw(permission(true), 0);
        int open = cards.height(frame, permission(true), 200);
        draw(permission(false), 16);
        draw(permission(false), 16 + Ease.T3);
        assertEquals(2 + 14 + 2, cards.height(frame, permission(false), 200));
        assertTrue(open > 18);
        assertTrue(surface.texts.contains("Allowed"));
        assertFalse(frame.click(150, 50), "a folded card has no buttons");
    }

    @Test
    void digitsPickOptionsAndTheOneAfterTheLastOpensOther() {
        draw(question(), 0);
        assertTrue(cards.keyPressed(50, 0, true));   // "2"
        assertTrue(cards.keyPressed(51, 0, true));   // "3":其他
        assertTrue(cards.typing());
        type("spruce");
        assertTrue(cards.keyPressed(KeyCodes.ENTER, 0, true));
        assertEquals(List.of("pick q 1", "other q spruce"), events);
    }

    @Test
    void aBoldLineIsWrappedByItsBoldWidthSoNoneRunsPastTheCard() {
        RecordingSurface wide = new RecordingSurface() {
            @Override
            public int textWidth(String text) {
                return text.startsWith("§l") ? (text.length() - 2) * 7 : text.length() * 6;   // 粗体每个字宽一点
            }
        };
        AskCards.Question asked = new AskCards.Question("q", true, "Question", false, "Review", List.of(), "Submit",
                "aaaaaaaaa bbbbbbbbb cccccccccc", List.of(new AskCards.Option("Oak", null, false),
                new AskCards.Option("Birch", null, false)), "Other", "Tell her", false, "Next", NONE);
        frame.begin(wide, PAL, 0, 0, 0);
        cards.beginFrame();
        cards.draw(frame, asked, 0, 0, 200);
        assertTrue(wide.texts.contains("§laaaaaaaaa bbbbbbbbb"), "the question fits one line in regular weight, not in bold: " + wide.texts);
        assertTrue(wide.texts.contains("§lcccccccccc"));
        for (String text : wide.texts) {
            if (text.startsWith("§l")) assertTrue(wide.textWidth(text) <= 200 - 16, text);
        }
    }

    @Test
    void theReviewShowsEveryAnswerWholeHoweverLongItsQuestion() {
        String longQuestion = "Which of the three places we looked at yesterday should the new storage room go next to?";
        AskCards.Question review = new AskCards.Question("q", true, "Question", true, "Review",
                List.of(new AskCards.Reviewed(longQuestion, "By the smelter"), new AskCards.Reviewed("Roof?", "Slate")),
                "Submit", "", List.of(), "Other", "Tell her", false, "Next", NONE);
        draw(review, 0);
        assertTrue(surface.texts.contains("By the smelter"));
        assertTrue(surface.texts.contains("Slate"));
        assertFalse(surface.texts.contains(longQuestion), "a question wider than the card is wrapped, not cut");
        String drawn = String.join(" ", surface.texts);
        for (String word : longQuestion.split(" ")) assertTrue(drawn.contains(word), word);
        assertTrue(frame.click(100, cards.height(frame, review, 200) - 14), "the submit button sits under the last answer");
        assertEquals(List.of("submit q"), events);
    }

    @Test
    void theHostHearsWhenACardInputTakesTheKeyboardAndWhenItGivesItBack() {
        List<Boolean> heard = new ArrayList<>();
        cards.onTyping(heard::add);
        draw(question(), 0);
        cards.keyPressed(51, 0, true);   // "3":其他
        cards.keyPressed(KeyCodes.ESCAPE, 0, true);
        cards.keyPressed(51, 0, true);
        cards.blur();
        cards.blur();
        assertEquals(List.of(true, false, true, false), heard);
    }

    @Test
    void digitsAreLeftAloneWhileTheComposerHasText() {
        draw(question(), 0);
        assertFalse(cards.keyPressed(50, 0, false));
        assertTrue(cards.keyPressed(KeyCodes.ESCAPE, 0, false));
        assertEquals(List.of("decline q"), events);
    }

    @Test
    void clickingAnOptionPicksIt() {
        draw(question(), 0);
        assertTrue(frame.click(100, 45));    // 第一个选项
        assertEquals(List.of("pick q 0"), events);
    }
}
