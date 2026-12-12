package com.dwinovo.numen.api.client.screen.chat;

import com.dwinovo.numen.api.agent.tool.Asking;
import com.dwinovo.numen.api.agent.tool.Questions.Answer;
import com.dwinovo.numen.api.agent.tool.Questions.Option;
import com.dwinovo.numen.api.agent.tool.Questions.Question;
import com.dwinovo.numen.api.agent.tool.Questions.Reply;
import com.dwinovo.numen.api.client.ui.KeyCodes;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 她挂着提问时,对话流里的提问卡接键盘:数字键选、核对页数字 1 交、Esc 是现在不想答、左键回上一题;输入行里有字时数字与方向键归输入行。 */
class ChatCardsQuestionTest {

    private static final int KEY_1 = 49;
    private static final int KEY_2 = 50;

    private final List<Reply> replies = new ArrayList<>();
    private Asking asking;
    private final com.dwinovo.numen.api.client.ui.part.AskCards cards = new com.dwinovo.numen.api.client.ui.part.AskCards(
            ChatCards.EVENTS, () -> asking == null ? null : ChatCards.question(asking), () -> null);

    private static Question single(String text) {
        return new Question(text, "h", List.of(new Option("a", "first"), new Option("b", "second")), false);
    }

    private static Question multi(String text) {
        return new Question(text, "h", List.of(new Option("x", ""), new Option("y", ""), new Option("z", "")), true);
    }

    private void ask(Question... questions) {
        asking = new Asking(List.of(questions), replies::add);
        cards.beginFrame();
    }

    @Test
    void aNumberKeyPicksTheOption() {
        ask(single("Q?"));
        assertTrue(cards.keyPressed(KEY_2, 0, true));
        assertEquals(List.of(new Reply.Answered(List.of(new Answer("Q?", "b")))), replies);
    }

    @Test
    void withWordsInTheComposerANumberIsJustTheNumber() {
        ask(single("Q?"));
        assertFalse(cards.keyPressed(KEY_1, 0, false), "left to the composer to type");
        assertTrue(replies.isEmpty());
    }

    @Test
    void escapeSaysNotNow() {
        ask(single("Q?"));
        assertTrue(cards.keyPressed(KeyCodes.ESCAPE, 0, false));
        assertEquals(List.of(new Reply.Declined()), replies);
    }

    @Test
    void severalQuestionsAndAMultiSelectEndInAReviewThatNumberOneSubmits() {
        ask(single("Q1?"), multi("Q2?"));
        cards.keyPressed(KEY_1, 0, true);
        cards.keyPressed(KEY_1, 0, true);
        cards.keyPressed(KEY_2, 0, true);
        assertTrue(replies.isEmpty(), "toggling picks does not hand in anything");
        asking.next();
        assertTrue(asking.reviewing());
        cards.keyPressed(KEY_1, 0, true);
        assertEquals(List.of(new Reply.Answered(List.of(new Answer("Q1?", "a"), new Answer("Q2?", "x, y")))),
                replies);
    }

    @Test
    void theCounterNamesTheQuestionBeingAskedAndTheReviewListsEachAnswerApart() {
        ask(single("Q1?"), single("Q2?"));
        assertTrue(ChatCards.question(asking).top().endsWith(" 1/2"));
        cards.keyPressed(KEY_1, 0, true);
        assertTrue(ChatCards.question(asking).top().endsWith(" 2/2"));
        cards.keyPressed(KEY_2, 0, true);
        var review = ChatCards.question(asking);
        assertTrue(review.reviewing());
        assertFalse(review.top().contains("/"), "the review is not one of the questions");
        assertEquals(List.of(new com.dwinovo.numen.api.client.ui.part.AskCards.Reviewed("Q1?", "a"),
                new com.dwinovo.numen.api.client.ui.part.AskCards.Reviewed("Q2?", "b")), review.reviewed());
    }

    @Test
    void theLeftKeyGoesBackToTheQuestionBefore() {
        ask(single("Q1?"), single("Q2?"));
        cards.keyPressed(KEY_1, 0, true);
        assertEquals(1, asking.step());
        cards.keyPressed(KeyCodes.LEFT, 0, true);
        assertEquals(0, asking.step());
    }
}
